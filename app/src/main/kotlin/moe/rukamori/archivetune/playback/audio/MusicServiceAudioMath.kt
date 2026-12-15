package moe.rukamori.archivetune.playback.audio

import moe.rukamori.archivetune.playback.EqSettings
import moe.rukamori.archivetune.playback.MusicService

import moe.rukamori.archivetune.playback.audio.AudioPolicyConstants

import androidx.datastore.preferences.core.Preferences
import moe.rukamori.archivetune.audiodsp.TenBandEqAudioProcessor
import moe.rukamori.archivetune.constants.AudioNormalizationAdaptiveKey
import moe.rukamori.archivetune.constants.AudioNormalizationKey
import moe.rukamori.archivetune.constants.AudioNormalizationTargetLufsKey
import moe.rukamori.archivetune.constants.EqualizerBandLevelsMbKey
import moe.rukamori.archivetune.constants.EqualizerBassBoostEnabledKey
import moe.rukamori.archivetune.constants.EqualizerBassBoostStrengthKey
import moe.rukamori.archivetune.constants.EqualizerEnabledKey
import moe.rukamori.archivetune.constants.EqualizerOutputGainEnabledKey
import moe.rukamori.archivetune.constants.EqualizerOutputGainMbKey
import moe.rukamori.archivetune.constants.EqualizerReverbMixKey
import moe.rukamori.archivetune.constants.EqualizerReverbRoomSizeKey
import moe.rukamori.archivetune.constants.EqualizerSoftLimiterEnabledKey
import moe.rukamori.archivetune.constants.EqualizerSpatialModeKey
import moe.rukamori.archivetune.constants.EqualizerSpatialStrengthKey
import moe.rukamori.archivetune.constants.EqualizerVirtualizerEnabledKey
import moe.rukamori.archivetune.constants.EqualizerVirtualizerStrengthKey
import moe.rukamori.archivetune.constants.EqualizerVolumeBoostPercentKey
import moe.rukamori.archivetune.db.entities.FormatEntity
import timber.log.Timber
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.pow

internal fun MusicService.readEqSettingsFromPrefs(prefs: Preferences): EqSettings {
    val levels = decodeBandLevelsMb(prefs[EqualizerBandLevelsMbKey])
    return EqSettings(
        enabled = prefs[EqualizerEnabledKey] ?: false,
        bandLevelsMb = levels,
        outputGainEnabled = prefs[EqualizerOutputGainEnabledKey] ?: false,
        outputGainMb = (prefs[EqualizerOutputGainMbKey] ?: 0).coerceIn(
            TenBandEqAudioProcessor.MIN_PREAMP_MB,
            TenBandEqAudioProcessor.MAX_PREAMP_MB,
        ),
        bassBoostEnabled = prefs[EqualizerBassBoostEnabledKey] ?: false,
        bassBoostStrength = (prefs[EqualizerBassBoostStrengthKey] ?: 0).coerceIn(0, 1000),
        virtualizerEnabled = prefs[EqualizerVirtualizerEnabledKey] ?: false,
        virtualizerStrength = (prefs[EqualizerVirtualizerStrengthKey] ?: 0).coerceIn(0, 1000),
        volumeBoostPercent = (prefs[EqualizerVolumeBoostPercentKey] ?: TenBandEqAudioProcessor.MIN_VOLUME_BOOST_PERCENT).coerceIn(
            TenBandEqAudioProcessor.MIN_VOLUME_BOOST_PERCENT,
            TenBandEqAudioProcessor.MAX_VOLUME_BOOST_PERCENT,
        ),
        softLimiterEnabled = prefs[EqualizerSoftLimiterEnabledKey] ?: true,
        spatialMode = (prefs[EqualizerSpatialModeKey] ?: TenBandEqAudioProcessor.SPATIAL_MODE_OFF).coerceIn(
            TenBandEqAudioProcessor.SPATIAL_MODE_OFF,
            TenBandEqAudioProcessor.SPATIAL_MODE_BINAURAL,
        ),
        spatialStrength = (prefs[EqualizerSpatialStrengthKey] ?: TenBandEqAudioProcessor.DEFAULT_SPATIAL_STRENGTH).coerceIn(0, 100),
        reverbMixPercent = (prefs[EqualizerReverbMixKey] ?: TenBandEqAudioProcessor.DEFAULT_REVERB_MIX).coerceIn(0, 100),
        reverbRoomSizePercent = (prefs[EqualizerReverbRoomSizeKey] ?: TenBandEqAudioProcessor.DEFAULT_REVERB_ROOM_SIZE).coerceIn(0, 100),
        adaptiveLoudnessEnabled = (prefs[AudioNormalizationKey] ?: true) && (prefs[AudioNormalizationAdaptiveKey] ?: true),
        targetLufs = (prefs[AudioNormalizationTargetLufsKey] ?: -14f).coerceIn(-24f, -8f),
    )
}

internal fun MusicService.resampleLevelsByIndex(levelsMb: List<Int>, targetCount: Int): List<Int> {
    if (targetCount <= 0) return emptyList()
    if (levelsMb.isEmpty()) return List(targetCount) { 0 }
    if (levelsMb.size == targetCount) return levelsMb
    if (targetCount == 1) return listOf(levelsMb.sum() / levelsMb.size)
    val lastIndex = levelsMb.lastIndex.toFloat().coerceAtLeast(1f)
    return List(targetCount) { i ->
        val pos = i.toFloat() * lastIndex / (targetCount - 1).toFloat()
        val lo = kotlin.math.floor(pos).toInt().coerceIn(0, levelsMb.lastIndex)
        val hi = kotlin.math.ceil(pos).toInt().coerceIn(0, levelsMb.lastIndex)
        val t = (pos - lo.toFloat()).coerceIn(0f, 1f)
        val a = levelsMb[lo]
        val b = levelsMb[hi]
        (a + ((b - a) * t)).toInt()
    }
}

internal fun MusicService.calculateEffectivePlayerVolume(playerVolume: Float, normalizeFactor: Float, audioFocusVolumeFactor: Float): Float {
    val safePlayerVolume = playerVolume.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 1f
    val safeNormalizeFactor = normalizeFactor.takeIf { it.isFinite() }?.coerceIn(AudioPolicyConstants.MIN_AUDIO_NORMALIZATION_FACTOR, AudioPolicyConstants.MAX_AUDIO_NORMALIZATION_FACTOR) ?: 1f
    val safeAudioFocusVolumeFactor = audioFocusVolumeFactor.takeIf { it.isFinite() }?.coerceIn(AudioPolicyConstants.MIN_AUDIO_FOCUS_VOLUME_FACTOR, 1f) ?: 1f
    return (safePlayerVolume * safeNormalizeFactor * safeAudioFocusVolumeFactor).coerceIn(0f, maxSafeGainFactor)
}

internal val audioNormalizationFactorCache = ConcurrentHashMap<String, Float>()

@Volatile
internal var audioNormalizationTargetLufs: Float = -14f

@Volatile
internal var currentTrackHasLoudnessMetadata: Boolean = false

internal fun calculateAudioNormalizationFactor(
    format: FormatEntity?,
    normalizeAudio: Boolean,
    targetLufs: Float = audioNormalizationTargetLufs,
): Float {
    Timber.tag("AudioNormalization").d("Audio normalization enabled: $normalizeAudio, targetLufs: $targetLufs")
    Timber.tag("AudioNormalization").d("Format loudnessDb: ${format?.loudnessDb}, perceptualLoudnessDb: ${format?.perceptualLoudnessDb}")

    if (!normalizeAudio) {
        Timber.tag("AudioNormalization").d("Normalization disabled - using factor 1.0")
        return 1f
    }

    val loudnessDb = format?.normalizationLoudnessDb()
    if (loudnessDb == null || !loudnessDb.isFinite()) {
        Timber.tag("AudioNormalization").w("Normalization enabled but no valid loudness data available - adaptive DSP fallback eligible")
        return 1f
    }

    // YouTube loudnessDb is referenced to -14 LUFS; shift smoothly by (targetLufs - (-14))
    val targetOffsetDb = (targetLufs.coerceIn(-24f, -8f) - (-14f))
    val rawFactor = 10f.pow((-loudnessDb + targetOffsetDb) / 20f)
    val factor =
        if (rawFactor.isFinite()) {
            rawFactor.coerceIn(AudioPolicyConstants.MIN_AUDIO_NORMALIZATION_FACTOR, AudioPolicyConstants.MAX_AUDIO_NORMALIZATION_FACTOR)
        } else {
            1f
        }

    if (factor != rawFactor) {
        Timber.tag("AudioNormalization").d("Normalization factor clamped from $rawFactor to $factor")
    }
    Timber.tag("AudioNormalization").i("Applying normalization factor: $factor (target=$targetLufs LUFS)")
    return factor
}

internal fun resolveAudioNormalizationFactor(
    mediaId: String?,
    format: FormatEntity?,
    normalizeAudio: Boolean,
): Float {
    val currentMediaId = mediaId?.takeIf { it.isNotBlank() } ?: run {
        currentTrackHasLoudnessMetadata = false
        return 1f
    }
    if (!normalizeAudio) {
        currentTrackHasLoudnessMetadata = false
        return 1f
    }

    if (format?.id == currentMediaId || format?.id?.startsWith("${currentMediaId}_") == true) {
        val hasLoudness = format.normalizationLoudnessDb()?.isFinite() == true
        currentTrackHasLoudnessMetadata = hasLoudness
        val factor = calculateAudioNormalizationFactor(format, normalizeAudio = true)
        audioNormalizationFactorCache[currentMediaId] = factor
        return factor
    }

    val cached = audioNormalizationFactorCache[currentMediaId]
    currentTrackHasLoudnessMetadata = cached != null && cached != 1f
    return cached ?: 1f
}

private fun FormatEntity.normalizationLoudnessDb(): Float? =
    sequenceOf(perceptualLoudnessDb, loudnessDb)
        .mapNotNull { it?.toFloat() }
        .firstOrNull { it.isFinite() }
