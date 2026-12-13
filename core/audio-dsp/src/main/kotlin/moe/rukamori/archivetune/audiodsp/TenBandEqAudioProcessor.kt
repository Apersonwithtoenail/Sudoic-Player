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
import kotlin.math.pow
import kotlin.math.sin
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

    // Gain & soft limiter state
    private var totalLinearGain = 1.0
    private var softLimiterEnabled = true
    private var processingActive = false
    private var limiterGain = 1.0
    private var attackCoeff = 0.0
    private var releaseCoeff = 0.0

    fun updateSettings(
        eqEnabled: Boolean,
        bandLevelsMb: List<Int>,
        preampEnabled: Boolean,
        preampMb: Int,
        volumeBoostPercent: Int,
        softLimiterEnabled: Boolean,
    ) {
        val tenBandsMb = resampleToTenBandsMb(bandLevelsMb)
        val gainsDb = DoubleArray(BAND_COUNT) { i -> tenBandsMb[i] / 100.0 }
        val clampedPreampDb = preampMb.coerceIn(MIN_PREAMP_MB, MAX_PREAMP_MB) / 100.0
        val clampedBoost = volumeBoostPercent.coerceIn(MIN_VOLUME_BOOST_PERCENT, MAX_VOLUME_BOOST_PERCENT)

        pendingConfig =
            DspConfig(
                eqEnabled = eqEnabled,
                bandGainsDb = gainsDb,
                preampEnabled = preampEnabled,
                preampDb = clampedPreampDb,
                volumeBoostPercent = clampedBoost,
                softLimiterEnabled = softLimiterEnabled,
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

        processingActive = activeBandCount > 0 || abs(totalLinearGain - 1.0) > 1e-4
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

        if (!processingActive) {
            val output = replaceOutputBuffer(inputBuffer.remaining())
            output.order(ByteOrder.nativeOrder())
            output.put(inputBuffer)
            output.flip()
            return
        }

        val isFloat = encoding == C.ENCODING_PCM_FLOAT
        val bytesPerSample = if (isFloat) 4 else 2
        val frameSizeBytes = bytesPerSample * channelCount
        val frames = inputBuffer.remaining() / frameSizeBytes
        if (frames <= 0) return

        val outputBytes = frames * frameSizeBytes
        val output = replaceOutputBuffer(outputBytes)
        output.order(ByteOrder.nativeOrder())

        val inOrder = inputBuffer.order()
        inputBuffer.order(ByteOrder.nativeOrder())

        val channels = channelCount
        val gain = totalLinearGain
        val runLimiter = softLimiterEnabled
        val activeBands = activeBandCount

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
                        z1[stateIdx] = b1[band] * sample - a1[band] * out + z2[stateIdx]
                        z2[stateIdx] = b2[band] * sample - a2[band] * out
                        sample = out
                    }
                }

                sample *= gain
                frameSamples[ch] = sample

                val absSample = abs(sample)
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
        limiterGain = 1.0
    }

    override fun onReset() {
        z1 = DoubleArray(0)
        z2 = DoubleArray(0)
        frameSamples = DoubleArray(0)
        channelCount = 0
        sampleRate = 0
        encoding = C.ENCODING_INVALID
        limiterGain = 1.0
        appliedConfigVersion = -1
    }
}
