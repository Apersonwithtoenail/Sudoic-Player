/*
 * Sudoic (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.audiodsp

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Software 10-band ISO peaking equalizer, preamp, clean volume booster (>100%),
 * and linked stereo soft limiter implemented as a Media3 [BaseAudioProcessor].
 *
 * Runs directly on decoded PCM frames inside ExoPlayer's audio sink chain, so it works
 * identically across Bluetooth, wired headphones, USB DACs, and speakers without OEM
 * AudioEffect / Equalizer driver quirks.
 */
@UnstableApi
class TenBandEqAudioProcessor : BaseAudioProcessor() {
    companion object {
        const val BAND_COUNT = 10
        const val MIN_BAND_LEVEL_MB = -1500
        const val MAX_BAND_LEVEL_MB = 1500
        const val MIN_PREAMP_MB = -1500
        const val MAX_PREAMP_MB = 1500
        const val MIN_VOLUME_BOOST_PERCENT = 100
        const val MAX_VOLUME_BOOST_PERCENT = 200
        const val MAX_VOLUME_BOOST_DB = 12.0

        const val SPATIAL_MODE_OFF = 0
        const val SPATIAL_MODE_CROSSFEED = 1
        const val SPATIAL_MODE_WIDE = 2
        const val SPATIAL_MODE_BINAURAL = 3
        const val DEFAULT_SPATIAL_STRENGTH = 60

        const val DEFAULT_REVERB_MIX = 0
        const val DEFAULT_REVERB_ROOM_SIZE = 68
        const val DEFAULT_TARGET_LUFS = -14.0

        // Freeverb-inspired prime comb & allpass lengths at 44.1 kHz
        private val COMB_BASE_L = intArrayOf(1116, 1188, 1277, 1356)
        private const val COMB_STEREO_SPREAD = 23
        private val ALLPASS_BASE_L = intArrayOf(556, 441)
        private const val ALLPASS_FEEDBACK = 0.5
        private const val REVERB_INPUT_GAIN = 0.015
        private const val ADAPTIVE_RMS_WINDOW_SEC = 2.2
        private const val ADAPTIVE_GAIN_SMOOTH_SEC = 0.45
        private const val ADAPTIVE_SILENCE_GATE_POWER = 6.3e-5 // ~ -42 dBFS

        /** Standard ISO 10-band 1-octave center frequencies (matches AutoEq FixedBandEQ). */
        val BAND_FREQUENCIES_HZ: IntArray =
            intArrayOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)

        private const val PEAKING_Q = 1.4142135623730951 // sqrt(2) for 1-octave bandwidth
        private const val GAIN_EPSILON_DB = 0.05
        private const val LIMITER_THRESHOLD = 0.85
        private const val LIMITER_HEADROOM = 1.0 - LIMITER_THRESHOLD
        private const val LIMITER_ATTACK_SEC = 0.001
        private const val LIMITER_RELEASE_SEC = 0.080

        fun volumeBoostPercentToDb(boostPercent: Int): Double {
            val clamped = boostPercent.coerceIn(MIN_VOLUME_BOOST_PERCENT, MAX_VOLUME_BOOST_PERCENT)
            return ((clamped - MIN_VOLUME_BOOST_PERCENT) / 100.0) * MAX_VOLUME_BOOST_DB
        }

        fun resampleToTenBandsMb(levelsMb: List<Int>): IntArray {
            if (levelsMb.isEmpty()) return IntArray(BAND_COUNT)
            if (levelsMb.size == BAND_COUNT) {
                return IntArray(BAND_COUNT) { idx ->
                    levelsMb[idx].coerceIn(MIN_BAND_LEVEL_MB, MAX_BAND_LEVEL_MB)
                }
            }
            val lastIndex = levelsMb.lastIndex.toFloat().coerceAtLeast(1f)
            return IntArray(BAND_COUNT) { i ->
                val pos = i.toFloat() * lastIndex / (BAND_COUNT - 1).toFloat()
                val lo = floor(pos).toInt().coerceIn(0, levelsMb.lastIndex)
                val hi = ceil(pos).toInt().coerceIn(0, levelsMb.lastIndex)
                val t = (pos - lo.toFloat()).coerceIn(0f, 1f)
                val interpolated = (levelsMb[lo] + (levelsMb[hi] - levelsMb[lo]) * t).toInt()
                interpolated.coerceIn(MIN_BAND_LEVEL_MB, MAX_BAND_LEVEL_MB)
            }
        }
    }

    private data class DspConfig(
        val eqEnabled: Boolean = false,
        val bandGainsDb: DoubleArray = DoubleArray(BAND_COUNT),
        val preampEnabled: Boolean = false,
        val preampDb: Double = 0.0,
        val volumeBoostPercent: Int = MIN_VOLUME_BOOST_PERCENT,
        val softLimiterEnabled: Boolean = true,
        val spatialMode: Int = SPATIAL_MODE_OFF,
        val spatialStrength: Int = DEFAULT_SPATIAL_STRENGTH,
        val reverbMixPercent: Int = DEFAULT_REVERB_MIX,
        val reverbRoomSizePercent: Int = DEFAULT_REVERB_ROOM_SIZE,
        val adaptiveLoudnessEnabled: Boolean = false,
        val targetLufs: Double = DEFAULT_TARGET_LUFS,
    )

    @Volatile
    private var pendingConfig: DspConfig = DspConfig()
    private val configVersion = AtomicInteger(0)
    private var appliedConfigVersion = -1

    // Audio format state (owned exclusively by ExoPlayer's audio thread)
    private var channelCount = 0
    private var sampleRate = 0
    private var encoding = C.ENCODING_INVALID

    // Biquad coefficients per band (Direct Form II Transposed)
    private val b0 = DoubleArray(BAND_COUNT) { 1.0 }
    private val b1 = DoubleArray(BAND_COUNT)
    private val b2 = DoubleArray(BAND_COUNT)
    private val a1 = DoubleArray(BAND_COUNT)
    private val a2 = DoubleArray(BAND_COUNT)
    private val bandActive = BooleanArray(BAND_COUNT)
    private var activeBandCount = 0

    // Filter state: indexed as [band * channelCount + channel]
    private var z1 = DoubleArray(0)
    private var z2 = DoubleArray(0)
    private var frameSamples = DoubleArray(0)

    // Gain, spatial & soft limiter state
    private var totalLinearGain = 1.0
    private var softLimiterEnabled = true
    private var spatialMode = SPATIAL_MODE_OFF
    private var spatialAmount = 0.0
    private var processingActive = false
    private var limiterGain = 1.0
    private var attackCoeff = 0.0
    private var releaseCoeff = 0.0

    // Spatial / Crossfeed DSP state (stereo)
    private var spatialDelayL = DoubleArray(0)
    private var spatialDelayR = DoubleArray(0)
    private var spatialDelayMask = 0
    private var spatialWriteIdx = 0
    private var crossfeedDelaySamples = 12
    private var reflectionTap1Samples = 320
    private var reflectionTap2Samples = 610
    private var crossfeedLpCoeff = 0.0
    private var bassMonoLpCoeff = 0.0
    private var cfLpL = 0.0
    private var cfLpR = 0.0
    private var bassLpL = 0.0
    private var bassLpR = 0.0

    // Freeverb / Schroeder stereo reverb state
    private var combBufL: Array<DoubleArray> = emptyArray()
    private var combBufR: Array<DoubleArray> = emptyArray()
    private var combIdxL = IntArray(4)
    private var combIdxR = IntArray(4)
    private var combStoreL = DoubleArray(4)
    private var combStoreR = DoubleArray(4)
    private var apBufL: Array<DoubleArray> = emptyArray()
    private var apBufR: Array<DoubleArray> = emptyArray()
    private var apIdxL = IntArray(2)
    private var apIdxR = IntArray(2)
    private var reverbWet = 0.0
    private var reverbFeedback = 0.84
    private var reverbDamp = 0.25

    // Real-time EBU R128 adaptive loudness fallback (used when track lacks loudness metadata)
    private var adaptiveLoudnessActive = false
    private var adaptiveTargetDb = DEFAULT_TARGET_LUFS
    private var adaptiveRmsPower = 0.0398 // ~ -14 dBFS initial seed
    private var adaptiveGain = 1.0
    private var adaptiveRmsCoeff = 0.9999
    private var adaptiveGainCoeff = 0.9995

    fun updateSettings(
        eqEnabled: Boolean,
        bandLevelsMb: List<Int>,
        preampEnabled: Boolean,
        preampMb: Int,
        volumeBoostPercent: Int,
        softLimiterEnabled: Boolean,
        spatialMode: Int = SPATIAL_MODE_OFF,
        spatialStrength: Int = DEFAULT_SPATIAL_STRENGTH,
        reverbMixPercent: Int = DEFAULT_REVERB_MIX,
        reverbRoomSizePercent: Int = DEFAULT_REVERB_ROOM_SIZE,
        adaptiveLoudnessEnabled: Boolean = false,
        targetLufs: Double = DEFAULT_TARGET_LUFS,
    ) {
        val tenBandsMb = resampleToTenBandsMb(bandLevelsMb)
        val gainsDb = DoubleArray(BAND_COUNT) { i -> tenBandsMb[i] / 100.0 }
        val clampedPreampDb = preampMb.coerceIn(MIN_PREAMP_MB, MAX_PREAMP_MB) / 100.0
        val clampedBoost = volumeBoostPercent.coerceIn(MIN_VOLUME_BOOST_PERCENT, MAX_VOLUME_BOOST_PERCENT)
        val clampedSpatialMode = spatialMode.coerceIn(SPATIAL_MODE_OFF, SPATIAL_MODE_BINAURAL)
        val clampedSpatialStrength = spatialStrength.coerceIn(0, 100)
        val clampedReverbMix = reverbMixPercent.coerceIn(0, 100)
        val clampedReverbRoom = reverbRoomSizePercent.coerceIn(0, 100)
        val clampedTargetLufs = targetLufs.coerceIn(-24.0, -8.0)

        pendingConfig =
            DspConfig(
                eqEnabled = eqEnabled,
                bandGainsDb = gainsDb,
                preampEnabled = preampEnabled,
                preampDb = clampedPreampDb,
                volumeBoostPercent = clampedBoost,
                softLimiterEnabled = softLimiterEnabled,
                spatialMode = clampedSpatialMode,
                spatialStrength = clampedSpatialStrength,
                reverbMixPercent = clampedReverbMix,
                reverbRoomSizePercent = clampedReverbRoom,
                adaptiveLoudnessEnabled = adaptiveLoudnessEnabled,
                targetLufs = clampedTargetLufs,
            )
        configVersion.incrementAndGet()
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT &&
            inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT
        ) {
            channelCount = 0
            sampleRate = 0
            encoding = C.ENCODING_INVALID
            return AudioProcessor.AudioFormat.NOT_SET
        }
        if (inputAudioFormat.channelCount < 1 || inputAudioFormat.sampleRate <= 0) {
            channelCount = 0
            sampleRate = 0
            encoding = C.ENCODING_INVALID
            return AudioProcessor.AudioFormat.NOT_SET
        }

        channelCount = inputAudioFormat.channelCount
        sampleRate = inputAudioFormat.sampleRate
        encoding = inputAudioFormat.encoding

        z1 = DoubleArray(BAND_COUNT * channelCount)
        z2 = DoubleArray(BAND_COUNT * channelCount)
        frameSamples = DoubleArray(channelCount)

        limiterGain = 1.0
        attackCoeff = exp(-1.0 / (LIMITER_ATTACK_SEC * sampleRate.toDouble()))
        releaseCoeff = exp(-1.0 / (LIMITER_RELEASE_SEC * sampleRate.toDouble()))

        // Power-of-two ring buffer (~42ms @ 48kHz, ~21ms @ 96kHz) for BS2B ITD & studio reflections
        val ringSize = 2048
        spatialDelayL = DoubleArray(ringSize)
        spatialDelayR = DoubleArray(ringSize)
        spatialDelayMask = ringSize - 1
        spatialWriteIdx = 0
        crossfeedDelaySamples = (sampleRate * 0.00026).toInt().coerceIn(1, ringSize - 2)
        reflectionTap1Samples = (sampleRate * 0.0068).toInt().coerceIn(8, ringSize - 2)
        reflectionTap2Samples = (sampleRate * 0.0131).toInt().coerceIn(16, ringSize - 2)
        crossfeedLpCoeff = exp(-2.0 * PI * 700.0 / sampleRate.toDouble())
        bassMonoLpCoeff = exp(-2.0 * PI * 140.0 / sampleRate.toDouble())
        cfLpL = 0.0
        cfLpR = 0.0
        bassLpL = 0.0
        bassLpR = 0.0

        // Allocate Freeverb comb & allpass buffers scaled to current sample rate
        val srScale = sampleRate.toDouble() / 44100.0
        combBufL = Array(4) { i -> DoubleArray((COMB_BASE_L[i] * srScale).toInt().coerceAtLeast(32)) }
        combBufR = Array(4) { i -> DoubleArray(((COMB_BASE_L[i] + COMB_STEREO_SPREAD) * srScale).toInt().coerceAtLeast(32)) }
        combIdxL.fill(0)
        combIdxR.fill(0)
        combStoreL.fill(0.0)
        combStoreR.fill(0.0)
        apBufL = Array(2) { i -> DoubleArray((ALLPASS_BASE_L[i] * srScale).toInt().coerceAtLeast(16)) }
        apBufR = Array(2) { i -> DoubleArray(((ALLPASS_BASE_L[i] + COMB_STEREO_SPREAD) * srScale).toInt().coerceAtLeast(16)) }
        apIdxL.fill(0)
        apIdxR.fill(0)

        adaptiveRmsCoeff = exp(-1.0 / (ADAPTIVE_RMS_WINDOW_SEC * sampleRate.toDouble()))
        adaptiveGainCoeff = exp(-1.0 / (ADAPTIVE_GAIN_SMOOTH_SEC * sampleRate.toDouble()))
        adaptiveRmsPower = 0.0398
        adaptiveGain = 1.0

        // Force coefficient recalculation for the new sample rate.
        appliedConfigVersion = -1
        return inputAudioFormat
    }

    private fun refreshCoefficientsIfNeeded() {
        val currentVersion = configVersion.get()
        if (currentVersion == appliedConfigVersion) return
        appliedConfigVersion = currentVersion

        val config = pendingConfig
        val fs = sampleRate.toDouble()
        val nyquist = fs * 0.49

        var activeCount = 0
        for (band in 0 until BAND_COUNT) {
            val gainDb = if (config.eqEnabled) config.bandGainsDb[band] else 0.0
            val freqHz = BAND_FREQUENCIES_HZ[band].toDouble()
            if (abs(gainDb) < GAIN_EPSILON_DB || freqHz >= nyquist) {
                bandActive[band] = false
                b0[band] = 1.0
                b1[band] = 0.0
                b2[band] = 0.0
                a1[band] = 0.0
                a2[band] = 0.0
                continue
            }

            val a = 10.0.pow(gainDb / 40.0)
            val omega = 2.0 * PI * freqHz / fs
            val sinW = sin(omega)
            val cosW = cos(omega)
            val alpha = sinW / (2.0 * PEAKING_Q)

            val rawB0 = 1.0 + alpha * a
            val rawB1 = -2.0 * cosW
            val rawB2 = 1.0 - alpha * a
            val rawA0 = 1.0 + alpha / a
            val rawA1 = -2.0 * cosW
            val rawA2 = 1.0 - alpha / a

            val invA0 = 1.0 / rawA0
            b0[band] = rawB0 * invA0
            b1[band] = rawB1 * invA0
            b2[band] = rawB2 * invA0
            a1[band] = rawA1 * invA0
            a2[band] = rawA2 * invA0
            bandActive[band] = true
            activeCount++
        }
        activeBandCount = activeCount

        val effectivePreampDb = if (config.preampEnabled) config.preampDb else 0.0
        val boostDb = volumeBoostPercentToDb(config.volumeBoostPercent)
        val totalGainDb = effectivePreampDb + boostDb
        totalLinearGain = if (abs(totalGainDb) < GAIN_EPSILON_DB) 1.0 else 10.0.pow(totalGainDb / 20.0)
        softLimiterEnabled = config.softLimiterEnabled
        spatialMode = config.spatialMode
        spatialAmount = (config.spatialStrength.coerceIn(0, 100) / 100.0)
        val spatialActive = channelCount == 2 && spatialMode != SPATIAL_MODE_OFF && spatialAmount > 0.01

        reverbWet = (config.reverbMixPercent.coerceIn(0, 100) / 100.0)
        val roomNorm = (config.reverbRoomSizePercent.coerceIn(0, 100) / 100.0)
        reverbFeedback = 0.70 + 0.22 * roomNorm // 0.70 .. 0.92 clean tail decay (prevents buildup/static)
        reverbDamp = 0.42 - 0.22 * roomNorm // Larger rooms sound airier
        val reverbActive = channelCount == 2 && reverbWet > 0.005

        adaptiveLoudnessActive = config.adaptiveLoudnessEnabled
        adaptiveTargetDb = config.targetLufs

        processingActive =
            activeBandCount > 0 ||
                abs(totalLinearGain - 1.0) > 1e-4 ||
                spatialActive ||
                reverbActive ||
                adaptiveLoudnessActive
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return

        if (!isActive || channelCount < 1 || sampleRate <= 0) {
            val output = replaceOutputBuffer(inputBuffer.remaining())
            output.order(ByteOrder.nativeOrder())
            output.put(inputBuffer)
            output.flip()
            return
        }

        refreshCoefficientsIfNeeded()

        val inOrder = inputBuffer.order()
        inputBuffer.order(ByteOrder.nativeOrder())

        val isFloat = encoding == C.ENCODING_PCM_FLOAT
        if (AudioLevelMeter.isWatched) {
            AudioLevelMeter.analyzePcm(
                buffer = inputBuffer,
                channelCount = channelCount,
                sampleRate = sampleRate,
                isFloat = isFloat,
            )
        }

        if (!processingActive) {
            inputBuffer.order(inOrder)
            val output = replaceOutputBuffer(inputBuffer.remaining())
            output.order(ByteOrder.nativeOrder())
            output.put(inputBuffer)
            output.flip()
            return
        }

        val bytesPerSample = if (isFloat) 4 else 2
        val frameSizeBytes = bytesPerSample * channelCount
        val frames = inputBuffer.remaining() / frameSizeBytes
        if (frames <= 0) {
            inputBuffer.order(inOrder)
            return
        }

        val outputBytes = frames * frameSizeBytes
        val output = replaceOutputBuffer(outputBytes)
        output.order(ByteOrder.nativeOrder())

        val channels = channelCount
        val gain = totalLinearGain
        val runLimiter = softLimiterEnabled
        val activeBands = activeBandCount
        val runSpatial = channels == 2 && spatialMode != SPATIAL_MODE_OFF && spatialAmount > 0.01
        val curSpatialMode = spatialMode
        val curSpatialAmt = spatialAmount
        val runReverb = channels == 2 && reverbWet > 0.005 && combBufL.size == 4 && apBufL.size == 2
        val curReverbWet = reverbWet
        val curReverbDry = 1.0 - 0.42 * curReverbWet
        val curFb = reverbFeedback
        val curDamp1 = reverbDamp
        val curDamp2 = 1.0 - curDamp1
        val runAdaptive = adaptiveLoudnessActive
        val targetLufsDb = adaptiveTargetDb

        for (frame in 0 until frames) {
            var framePeak = 0.0

            for (ch in 0 until channels) {
                var sample =
                    if (isFloat) {
                        inputBuffer.float.toDouble()
                    } else {
                        inputBuffer.short.toDouble() / 32768.0
                    }

                if (activeBands > 0) {
                    for (band in 0 until BAND_COUNT) {
                        if (!bandActive[band]) continue
                        val stateIdx = band * channels + ch
                        val out = b0[band] * sample + z1[stateIdx]
                        var nextZ1 = b1[band] * sample - a1[band] * out + z2[stateIdx]
                        var nextZ2 = b2[band] * sample - a2[band] * out
                        if (!nextZ1.isFinite() || abs(nextZ1) < 1e-18) nextZ1 = 0.0
                        if (!nextZ2.isFinite() || abs(nextZ2) < 1e-18) nextZ2 = 0.0
                        z1[stateIdx] = nextZ1
                        z2[stateIdx] = nextZ2
                        sample = if (out.isFinite()) out else 0.0
                    }
                }

                frameSamples[ch] = sample
            }

            // Optional software Spatial Audio / Headphone Crossfeed stage (stereo)
            if (runSpatial) {
                val inL = frameSamples[0]
                val inR = frameSamples[1]
                spatialDelayL[spatialWriteIdx] = inL
                spatialDelayR[spatialWriteIdx] = inR

                when (curSpatialMode) {
                    SPATIAL_MODE_CROSSFEED -> {
                        val delayedL = spatialDelayL[(spatialWriteIdx - crossfeedDelaySamples) and spatialDelayMask]
                        val delayedR = spatialDelayR[(spatialWriteIdx - crossfeedDelaySamples) and spatialDelayMask]
                        cfLpL = crossfeedLpCoeff * cfLpL + (1.0 - crossfeedLpCoeff) * delayedL
                        cfLpR = crossfeedLpCoeff * cfLpR + (1.0 - crossfeedLpCoeff) * delayedR
                        val bleed = 0.32 * curSpatialAmt
                        val direct = 1.0 - 0.14 * curSpatialAmt
                        frameSamples[0] = inL * direct + cfLpR * bleed
                        frameSamples[1] = inR * direct + cfLpL * bleed
                    }

                    SPATIAL_MODE_WIDE -> {
                        // Keep low bass (<140 Hz) anchored mono while widening mids/highs via M/S
                        bassLpL = bassMonoLpCoeff * bassLpL + (1.0 - bassMonoLpCoeff) * inL
                        bassLpR = bassMonoLpCoeff * bassLpR + (1.0 - bassMonoLpCoeff) * inR
                        val lowMono = 0.5 * (bassLpL + bassLpR)
                        val hiL = inL - bassLpL
                        val hiR = inR - bassLpR
                        val mid = 0.5 * (hiL + hiR)
                        val side = 0.5 * (hiL - hiR) * (1.0 + 0.55 * curSpatialAmt)
                        val norm = 1.0 / (1.0 + 0.15 * curSpatialAmt)
                        frameSamples[0] = (lowMono + mid + side) * norm
                        frameSamples[1] = (lowMono + mid - side) * norm
                    }

                    SPATIAL_MODE_BINAURAL -> {
                        val delayedL = spatialDelayL[(spatialWriteIdx - crossfeedDelaySamples) and spatialDelayMask]
                        val delayedR = spatialDelayR[(spatialWriteIdx - crossfeedDelaySamples) and spatialDelayMask]
                        cfLpL = crossfeedLpCoeff * cfLpL + (1.0 - crossfeedLpCoeff) * delayedL
                        cfLpR = crossfeedLpCoeff * cfLpR + (1.0 - crossfeedLpCoeff) * delayedR
                        val tap1R = spatialDelayR[(spatialWriteIdx - reflectionTap1Samples) and spatialDelayMask]
                        val tap1L = spatialDelayL[(spatialWriteIdx - reflectionTap1Samples) and spatialDelayMask]
                        val tap2L = spatialDelayL[(spatialWriteIdx - reflectionTap2Samples) and spatialDelayMask]
                        val tap2R = spatialDelayR[(spatialWriteIdx - reflectionTap2Samples) and spatialDelayMask]

                        val direct = 1.0 - 0.10 * curSpatialAmt
                        val cfBleed = 0.20 * curSpatialAmt
                        val room1 = 0.11 * curSpatialAmt
                        val room2 = 0.06 * curSpatialAmt
                        frameSamples[0] = inL * direct + cfLpR * cfBleed + tap1R * room1 - tap2L * room2
                        frameSamples[1] = inR * direct + cfLpL * cfBleed + tap1L * room1 - tap2R * room2
                    }
                }
                spatialWriteIdx = (spatialWriteIdx + 1) and spatialDelayMask
            }

            // Optional Freeverb / Schroeder Stereo Reverb stage ("Slowed + Reverb" / "Concert Hall")
            if (runReverb) {
                val dryL = frameSamples[0]
                val dryR = frameSamples[1]
                val monoIn = (dryL + dryR) * REVERB_INPUT_GAIN
                var accL = 0.0
                var accR = 0.0

                for (c in 0 until 4) {
                    val bufL = combBufL[c]
                    val idxL = combIdxL[c]
                    val outL = bufL[idxL]
                    var stL = outL * curDamp2 + combStoreL[c] * curDamp1
                    if (!stL.isFinite() || abs(stL) < 1e-18) stL = 0.0
                    combStoreL[c] = stL
                    val writeL = monoIn + stL * curFb
                    bufL[idxL] = if (writeL.isFinite()) writeL else 0.0
                    combIdxL[c] = if (idxL + 1 >= bufL.size) 0 else idxL + 1
                    accL += outL

                    val bufR = combBufR[c]
                    val idxR = combIdxR[c]
                    val outR = bufR[idxR]
                    var stR = outR * curDamp2 + combStoreR[c] * curDamp1
                    if (!stR.isFinite() || abs(stR) < 1e-18) stR = 0.0
                    combStoreR[c] = stR
                    val writeR = monoIn + stR * curFb
                    bufR[idxR] = if (writeR.isFinite()) writeR else 0.0
                    combIdxR[c] = if (idxR + 1 >= bufR.size) 0 else idxR + 1
                    accR += outR
                }

                for (a in 0 until 2) {
                    val bufL = apBufL[a]
                    val idxL = apIdxL[a]
                    val delayedL = bufL[idxL]
                    val outL = -accL + delayedL
                    bufL[idxL] = accL + delayedL * ALLPASS_FEEDBACK
                    apIdxL[a] = if (idxL + 1 >= bufL.size) 0 else idxL + 1
                    accL = outL

                    val bufR = apBufR[a]
                    val idxR = apIdxR[a]
                    val delayedR = bufR[idxR]
                    val outR = -accR + delayedR
                    bufR[idxR] = accR + delayedR * ALLPASS_FEEDBACK
                    apIdxR[a] = if (idxR + 1 >= bufR.size) 0 else idxR + 1
                    accR = outR
                }

                val wetGain = curReverbWet * 1.4
                frameSamples[0] = dryL * curReverbDry + (accL * 0.85 + accR * 0.15) * wetGain
                frameSamples[1] = dryR * curReverbDry + (accR * 0.85 + accL * 0.15) * wetGain
            }

            // Optional real-time EBU R128 adaptive leveling (for local tracks without loudness tags)
            val dynamicGain =
                if (runAdaptive) {
                    var powerSum = 0.0
                    for (ch in 0 until channels) {
                        val s = frameSamples[ch]
                        powerSum += s * s
                    }
                    val framePower = powerSum / channels
                    if (framePower > ADAPTIVE_SILENCE_GATE_POWER) {
                        adaptiveRmsPower = adaptiveRmsCoeff * adaptiveRmsPower + (1.0 - adaptiveRmsCoeff) * framePower
                        val rmsDb = 20.0 * log10(sqrt(adaptiveRmsPower).coerceAtLeast(1e-6))
                        val deltaDb = (targetLufsDb - rmsDb).coerceIn(-6.0, 6.0)
                        val desiredGain = 10.0.pow(deltaDb / 20.0)
                        adaptiveGain = adaptiveGainCoeff * adaptiveGain + (1.0 - adaptiveGainCoeff) * desiredGain
                    }
                    adaptiveGain
                } else {
                    1.0
                }

            val effectiveGain = gain * dynamicGain
            for (ch in 0 until channels) {
                val gained = frameSamples[ch] * effectiveGain
                frameSamples[ch] = gained
                val absSample = abs(gained)
                if (absSample > framePeak) {
                    framePeak = absSample
                }
            }

            if (runLimiter) {
                val targetGain =
                    if (framePeak > LIMITER_THRESHOLD) {
                        val compressed =
                            LIMITER_THRESHOLD +
                                LIMITER_HEADROOM * tanh((framePeak - LIMITER_THRESHOLD) / LIMITER_HEADROOM)
                        compressed / framePeak
                    } else {
                        1.0
                    }

                val coeff = if (targetGain < limiterGain) attackCoeff else releaseCoeff
                limiterGain = coeff * limiterGain + (1.0 - coeff) * targetGain

                for (ch in 0 until channels) {
                    var limited = frameSamples[ch] * limiterGain
                    // Safety soft-clip guard for ultra-fast single-sample transients
                    if (abs(limited) > 0.98) {
                        limited = 0.98 * tanh(limited / 0.98)
                    }
                    if (isFloat) {
                        output.putFloat(limited.toFloat().coerceIn(-1f, 1f))
                    } else {
                        val pcm16 = (limited * 32767.0).toInt().coerceIn(-32768, 32767).toShort()
                        output.putShort(pcm16)
                    }
                }
            } else {
                for (ch in 0 until channels) {
                    val clamped = frameSamples[ch].coerceIn(-1.0, 1.0)
                    if (isFloat) {
                        output.putFloat(clamped.toFloat())
                    } else {
                        val pcm16 = (clamped * 32767.0).toInt().coerceIn(-32768, 32767).toShort()
                        output.putShort(pcm16)
                    }
                }
            }
        }

        inputBuffer.order(inOrder)
        output.flip()
    }

    override fun onFlush() {
        z1.fill(0.0)
        z2.fill(0.0)
        spatialDelayL.fill(0.0)
        spatialDelayR.fill(0.0)
        spatialWriteIdx = 0
        cfLpL = 0.0
        cfLpR = 0.0
        bassLpL = 0.0
        bassLpR = 0.0
        for (buf in combBufL) buf.fill(0.0)
        for (buf in combBufR) buf.fill(0.0)
        for (buf in apBufL) buf.fill(0.0)
        for (buf in apBufR) buf.fill(0.0)
        combIdxL.fill(0)
        combIdxR.fill(0)
        combStoreL.fill(0.0)
        combStoreR.fill(0.0)
        apIdxL.fill(0)
        apIdxR.fill(0)
        adaptiveRmsPower = 0.0398
        adaptiveGain = 1.0
        limiterGain = 1.0
    }

    override fun onReset() {
        z1 = DoubleArray(0)
        z2 = DoubleArray(0)
        frameSamples = DoubleArray(0)
        spatialDelayL = DoubleArray(0)
        spatialDelayR = DoubleArray(0)
        spatialWriteIdx = 0
        cfLpL = 0.0
        cfLpR = 0.0
        bassLpL = 0.0
        bassLpR = 0.0
        combBufL = emptyArray()
        combBufR = emptyArray()
        apBufL = emptyArray()
        apBufR = emptyArray()
        combIdxL.fill(0)
        combIdxR.fill(0)
        combStoreL.fill(0.0)
        combStoreR.fill(0.0)
        apIdxL.fill(0)
        apIdxR.fill(0)
        adaptiveRmsPower = 0.0398
        adaptiveGain = 1.0
        channelCount = 0
        sampleRate = 0
        encoding = C.ENCODING_INVALID
        limiterGain = 1.0
        appliedConfigVersion = -1
    }
}
