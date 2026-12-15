/*
 * Sudoic (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.playback

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import moe.rukamori.archivetune.audiodsp.TenBandEqAudioProcessor

@Serializable
data class EqProfile(
    val id: String,
    val name: String,
    val bandCenterFreqHz: List<Int> = emptyList(),
    val bandLevelsMb: List<Int> = emptyList(),
    val outputGainMb: Int = 0,
    val bassBoostStrength: Int = 0,
    val virtualizerStrength: Int = 0,
)

@Serializable
data class EqProfilesPayload(
    @SerialName("profiles")
    val profiles: List<EqProfile> = emptyList(),
)

data class EqCapabilities(
    val bandCount: Int,
    val minBandLevelMb: Int,
    val maxBandLevelMb: Int,
    val centerFreqHz: List<Int>,
    val systemPresets: List<String>,
)

data class EqSettings(
    val enabled: Boolean,
    val bandLevelsMb: List<Int>,
    val outputGainEnabled: Boolean,
    val outputGainMb: Int,
    val bassBoostEnabled: Boolean,
    val bassBoostStrength: Int,
    val virtualizerEnabled: Boolean,
    val virtualizerStrength: Int,
    val volumeBoostPercent: Int = TenBandEqAudioProcessor.MIN_VOLUME_BOOST_PERCENT,
    val softLimiterEnabled: Boolean = true,
    val spatialMode: Int = TenBandEqAudioProcessor.SPATIAL_MODE_OFF,
    val spatialStrength: Int = TenBandEqAudioProcessor.DEFAULT_SPATIAL_STRENGTH,
    val reverbMixPercent: Int = TenBandEqAudioProcessor.DEFAULT_REVERB_MIX,
    val reverbRoomSizePercent: Int = TenBandEqAudioProcessor.DEFAULT_REVERB_ROOM_SIZE,
    val adaptiveLoudnessEnabled: Boolean = false,
    val targetLufs: Float = TenBandEqAudioProcessor.DEFAULT_TARGET_LUFS.toFloat(),
) {
    fun requiresSoftwareDsp(): Boolean =
        enabled ||
            (outputGainEnabled && outputGainMb != 0) ||
            volumeBoostPercent > TenBandEqAudioProcessor.MIN_VOLUME_BOOST_PERCENT ||
            (spatialMode != TenBandEqAudioProcessor.SPATIAL_MODE_OFF && spatialStrength > 0) ||
            reverbMixPercent > 0 ||
            adaptiveLoudnessEnabled
}

data class AudioOutputDeviceInfo(
    val id: String,
    val name: String,
    val kind: String,
)

data class BuiltInEqPreset(
    val name: String,
    val bandLevelsMb: List<Int>,
)

object SoftwareEqDefaults {
    val builtInPresets: List<BuiltInEqPreset> =
        listOf(
            BuiltInEqPreset("Bass Boost", listOf(550, 480, 360, 200, 60, 0, 0, 0, 0, 0)),
            BuiltInEqPreset("Vocal", listOf(-200, -150, -50, 150, 320, 360, 280, 120, 0, -100)),
            BuiltInEqPreset("Treble Boost", listOf(0, 0, 0, 0, 0, 120, 260, 420, 520, 560)),
            BuiltInEqPreset("Rock", listOf(420, 320, 160, -80, -120, 60, 240, 360, 420, 380)),
            BuiltInEqPreset("Pop", listOf(-120, 160, 320, 360, 220, 0, -100, -80, 120, 220)),
            BuiltInEqPreset("Jazz", listOf(280, 200, 120, 180, -120, -120, 0, 140, 240, 300)),
            BuiltInEqPreset("Classical", listOf(360, 280, 200, 140, -120, -120, 0, 180, 260, 340)),
            BuiltInEqPreset("Electronic", listOf(480, 400, 180, 0, -160, 120, 80, 220, 380, 440)),
            BuiltInEqPreset("Acoustic", listOf(320, 260, 160, 80, 180, 140, 240, 280, 240, 160)),
            BuiltInEqPreset("Loudness", listOf(520, 400, 180, 0, -180, 0, -60, 140, 420, 360)),
        )

    val capabilities: EqCapabilities =
        EqCapabilities(
            bandCount = TenBandEqAudioProcessor.BAND_COUNT,
            minBandLevelMb = TenBandEqAudioProcessor.MIN_BAND_LEVEL_MB,
            maxBandLevelMb = TenBandEqAudioProcessor.MAX_BAND_LEVEL_MB,
            centerFreqHz = TenBandEqAudioProcessor.BAND_FREQUENCIES_HZ.toList(),
            systemPresets = builtInPresets.map { it.name },
        )
}

internal object EqualizerJson {
    val json: Json =
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
}
