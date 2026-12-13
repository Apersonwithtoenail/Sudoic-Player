/*
 * Sudoic (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

@file:Suppress("DEPRECATION")

package moe.rukamori.archivetune.playback.audio

import android.content.Context
import android.database.ContentObserver
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.Virtualizer
import android.os.Handler
import android.os.Looper
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import moe.rukamori.archivetune.audiodsp.TenBandEqAudioProcessor
import moe.rukamori.archivetune.constants.EqualizerAutoSwitchByDeviceKey
import moe.rukamori.archivetune.constants.EqualizerBandLevelsMbKey
import moe.rukamori.archivetune.constants.EqualizerBassBoostEnabledKey
import moe.rukamori.archivetune.constants.EqualizerBassBoostStrengthKey
import moe.rukamori.archivetune.constants.EqualizerCustomProfilesJsonKey
import moe.rukamori.archivetune.constants.EqualizerDeviceProfilesJsonKey
import moe.rukamori.archivetune.constants.EqualizerEnabledKey
import moe.rukamori.archivetune.constants.EqualizerOutputGainEnabledKey
import moe.rukamori.archivetune.constants.EqualizerOutputGainMbKey
import moe.rukamori.archivetune.constants.EqualizerSelectedProfileIdKey
import moe.rukamori.archivetune.constants.EqualizerVirtualizerEnabledKey
import moe.rukamori.archivetune.constants.EqualizerVirtualizerStrengthKey
import moe.rukamori.archivetune.playback.AudioOutputDeviceInfo
import moe.rukamori.archivetune.playback.EqCapabilities
import moe.rukamori.archivetune.playback.EqProfilesPayload
import moe.rukamori.archivetune.playback.EqSettings
import moe.rukamori.archivetune.playback.EqualizerJson
import moe.rukamori.archivetune.playback.MusicService
import moe.rukamori.archivetune.playback.SoftwareEqDefaults
import java.util.concurrent.ConcurrentHashMap

class ServiceAudioPolicyHolder(
    private val context: Context,
    private val scope: CoroutineScope,
    private val ioScope: CoroutineScope,
    private val dataStore: DataStore<Preferences>,
    private val onAudioOutputDeviceChanged: () -> Unit,
    private val ensureAudioEffects: (Int) -> Unit,
    var desiredEqSettings: MutableStateFlow<EqSettings> =
        MutableStateFlow(
            EqSettings(
                enabled = false,
                bandLevelsMb = emptyList(),
                outputGainEnabled = false,
                outputGainMb = 0,
                bassBoostEnabled = false,
                bassBoostStrength = 0,
                virtualizerEnabled = false,
                virtualizerStrength = 0,
            ),
        ),
) {
    lateinit var audioManager: AudioManager
    var audioFocusRequest: AudioFocusRequest? = null
    var lastAudioFocusState: Int = AudioManager.AUDIOFOCUS_NONE
    var wasPlayingBeforeAudioFocusLoss: Boolean = false
    var hasAudioFocus: Boolean = false

    val audioFocusVolumeFactor = MutableStateFlow(1f)
    var audioRouteRecoveryJob: Job? = null
    var audiblePlaybackRecoveryJob: Job? = null
    var lastAudioOutputDeviceSignature: String? = null
    var lastAudioRouteRecoveryRealtimeMs: Long = 0L

    val audioDeviceCallback =
        object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<AudioDeviceInfo>) {
                if (addedDevices.any { it.isSink }) onAudioOutputDeviceChanged()
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<AudioDeviceInfo>) {
                if (removedDevices.any { it.isSink }) onAudioOutputDeviceChanged()
            }
        }

    var pauseOnDeviceMuteEnabled: Boolean = false
    var deviceMutePlaybackRecoveryVolumePercent: Int = 0
    var wasAutoPausedByDeviceMute: Boolean = false
    var muteRecoveryObserver: ContentObserver? = null
    var lastDeviceMutePlaybackNoticeAtElapsedMs: Long = 0L

    var playerVolume = MutableStateFlow(1f)
    var effectiveVolumeRampJob: Job? = null

    val normalizeFactor = MutableStateFlow(1f)
    val audioNormalizationFactorCache: ConcurrentHashMap<String, Float>
        get() = moe.rukamori.archivetune.playback.audio.audioNormalizationFactorCache
    var audioNormalizationEnabled: Boolean = true
    val maxSafeGainFactor: Float = AudioPolicyConstants.MAX_AUDIO_NORMALIZATION_FACTOR

    var isAudioEffectSessionOpened: Boolean = false
    var openedAudioSessionId: Int? = null
    val eqCapabilities = MutableStateFlow<EqCapabilities?>(SoftwareEqDefaults.capabilities)
    val activeOutputDevice =
        MutableStateFlow(
            AudioOutputDeviceInfo(
                id = "speaker:default",
                name = "Phone Speaker",
                kind = "Speaker",
            ),
        )

    var audioEffectsSessionId: Int? = null
    var audioEffectsInitializationJob: Job? = null
    var equalizer: Equalizer? = null
    var bassBoost: BassBoost? = null
    var virtualizer: Virtualizer? = null
    var loudnessEnhancer: LoudnessEnhancer? = null

    fun hasAudioFocusForPlayback(): Boolean = hasAudioFocus

    fun setupAudioFocusRequest(onAudioFocusChange: (Int) -> Unit) {
        audioFocusRequest = AudioManager.AUDIOFOCUS_GAIN.let { _ ->
            android.media.AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    android.media.AudioAttributes.Builder()
                        .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                ).setOnAudioFocusChangeListener { focusChange -> onAudioFocusChange(focusChange) }
                .setAcceptsDelayedFocusGain(true).build()
        }
    }

    fun registerAudioDeviceCallback(mainLooper: Looper, currentDeviceSignature: String?) {
        audioManager.registerAudioDeviceCallback(audioDeviceCallback, Handler(mainLooper))
        lastAudioOutputDeviceSignature = currentDeviceSignature
    }

    fun unregisterAudioDeviceCallback() {
        audioManager.unregisterAudioDeviceCallback(audioDeviceCallback)
    }

    fun cancelAudioRouteRecovery() {
        audioRouteRecoveryJob?.cancel()
    }

    fun cancelEffectiveVolumeRamp() {
        effectiveVolumeRampJob?.cancel()
        effectiveVolumeRampJob = null
    }

    fun detectCurrentOutputDevice(): AudioOutputDeviceInfo {
        if (!::audioManager.isInitialized) return activeOutputDevice.value
        val sinks =
            runCatching {
                audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).filter { it.isSink }
            }.getOrDefault(emptyList())

        val bt =
            sinks.firstOrNull {
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    it.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                    it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER ||
                    it.type == AudioDeviceInfo.TYPE_HEARING_AID
            }
        if (bt != null) {
            val rawName = bt.productName?.toString()?.trim().orEmpty().ifBlank { "Bluetooth Audio" }
            val key = "bt:${rawName.lowercase().replace(Regex("[^a-z0-9]+"), "-")}"
            return AudioOutputDeviceInfo(id = key, name = rawName, kind = "Bluetooth")
        }

        val usb =
            sinks.firstOrNull {
                it.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                    it.type == AudioDeviceInfo.TYPE_USB_DEVICE
            }
        if (usb != null) {
            val rawName = usb.productName?.toString()?.trim().orEmpty().ifBlank { "USB Audio" }
            val key = "usb:${rawName.lowercase().replace(Regex("[^a-z0-9]+"), "-")}"
            return AudioOutputDeviceInfo(id = key, name = rawName, kind = "USB")
        }

        val wired =
            sinks.firstOrNull {
                it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                    it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET
            }
        if (wired != null) {
            return AudioOutputDeviceInfo(id = "wired:headphones", name = "Wired Headphones", kind = "Wired")
        }

        return AudioOutputDeviceInfo(id = "speaker:default", name = "Phone Speaker", kind = "Speaker")
    }

    fun refreshActiveOutputDevice(applyAutoSwitch: Boolean) {
        val detected = detectCurrentOutputDevice()
        val previous = activeOutputDevice.value
        activeOutputDevice.value = detected
        if (!applyAutoSwitch || detected.id == previous.id) return

        ioScope.launch {
            val prefs = runCatching { dataStore.data.first() }.getOrNull() ?: return@launch
            val autoSwitchEnabled = prefs[EqualizerAutoSwitchByDeviceKey] ?: true
            if (!autoSwitchEnabled) return@launch

            val rawMap = prefs[EqualizerDeviceProfilesJsonKey].orEmpty()
            if (rawMap.isBlank()) return@launch
            val deviceMap =
                runCatching { EqualizerJson.json.decodeFromString<Map<String, String>>(rawMap) }
                    .getOrNull()
                    ?: return@launch
            val targetProfileId = deviceMap[detected.id]?.takeIf { it.isNotBlank() } ?: return@launch

            val appliedLabel: String? =
                when {
                    targetProfileId == "flat" -> {
                        val encoded = encodeBandLevelsMb(List(TenBandEqAudioProcessor.BAND_COUNT) { 0 })
                        dataStore.edit { p ->
                            p[EqualizerEnabledKey] = true
                            p[EqualizerBandLevelsMbKey] = encoded
                            p[EqualizerSelectedProfileIdKey] = "flat"
                        }
                        "Flat"
                    }
                    targetProfileId.startsWith("system:") -> {
                        val idx = targetProfileId.removePrefix("system:").toIntOrNull()
                        val preset = idx?.let { SoftwareEqDefaults.builtInPresets.getOrNull(it) }
                        if (preset != null) {
                            dataStore.edit { p ->
                                p[EqualizerEnabledKey] = true
                                p[EqualizerBandLevelsMbKey] = encodeBandLevelsMb(preset.bandLevelsMb)
                                p[EqualizerSelectedProfileIdKey] = targetProfileId
                            }
                            preset.name
                        } else {
                            null
                        }
                    }
                    targetProfileId.startsWith("profile:") -> {
                        val id = targetProfileId.removePrefix("profile:")
                        val payload =
                            runCatching {
                                EqualizerJson.json.decodeFromString<EqProfilesPayload>(
                                    prefs[EqualizerCustomProfilesJsonKey].orEmpty(),
                                )
                            }.getOrNull()
                        val profile = payload?.profiles?.firstOrNull { it.id == id }
                        if (profile != null) {
                            dataStore.edit { p ->
                                p[EqualizerEnabledKey] = true
                                p[EqualizerBandLevelsMbKey] = encodeBandLevelsMb(profile.bandLevelsMb)
                                p[EqualizerOutputGainMbKey] = profile.outputGainMb
                                p[EqualizerOutputGainEnabledKey] = profile.outputGainMb != 0
                                p[EqualizerBassBoostStrengthKey] = profile.bassBoostStrength
                                p[EqualizerBassBoostEnabledKey] = profile.bassBoostStrength != 0
                                p[EqualizerVirtualizerStrengthKey] = profile.virtualizerStrength
                                p[EqualizerVirtualizerEnabledKey] = profile.virtualizerStrength != 0
                                p[EqualizerSelectedProfileIdKey] = targetProfileId
                            }
                            profile.name
                        } else {
                            null
                        }
                    }
                    else -> null
                }

            if (appliedLabel != null) {
                scope.launch {
                    android.widget.Toast
                        .makeText(
                            context,
                            "Auto-EQ: $appliedLabel (${detected.name})",
                            android.widget.Toast.LENGTH_SHORT,
                        ).show()
                }
            }
        }
    }

    fun decodeBandLevelsMb(raw: String?): List<Int> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { EqualizerJson.json.decodeFromString<List<Int>>(raw) }.getOrNull() ?: emptyList()
    }

    fun encodeBandLevelsMb(levelsMb: List<Int>): String =
        runCatching {
            EqualizerJson.json.encodeToString(levelsMb)
        }.getOrNull().orEmpty()

    fun applyEqFlatPreset() {
        ioScope.launch {
            val bandCount = eqCapabilities.value?.bandCount ?: TenBandEqAudioProcessor.BAND_COUNT
            val encoded = encodeBandLevelsMb(List(bandCount.coerceAtLeast(TenBandEqAudioProcessor.BAND_COUNT)) { 0 })
            dataStore.edit { prefs ->
                prefs[EqualizerEnabledKey] = true
                prefs[EqualizerBandLevelsMbKey] = encoded
                prefs[EqualizerSelectedProfileIdKey] = "flat"
            }
        }
    }

    fun applySystemEqPreset(presetIndex: Int, localPlayerAudioSessionId: () -> Int) {
        val builtIn = SoftwareEqDefaults.builtInPresets.getOrNull(presetIndex)
        if (builtIn != null) {
            val encoded = encodeBandLevelsMb(builtIn.bandLevelsMb)
            if (encoded.isBlank()) return
            ioScope.launch {
                dataStore.edit { prefs ->
                    prefs[EqualizerEnabledKey] = true
                    prefs[EqualizerBandLevelsMbKey] = encoded
                    prefs[EqualizerSelectedProfileIdKey] = "system:$presetIndex"
                }
            }
            return
        }

        scope.launch {
            ensureAudioEffects(localPlayerAudioSessionId())
            val eq = equalizer ?: return@launch
            val maxPreset = readAudioEffectValue("equalizer preset count") { eq.numberOfPresets.toInt() } ?: 0
            if (presetIndex !in 0 until maxPreset) return@launch

            runCatching { eq.usePreset(presetIndex.toShort()) }.getOrNull() ?: return@launch

            val bandCount = readAudioEffectValue("equalizer band count") { eq.numberOfBands.toInt() } ?: 0
            val levels =
                (0 until bandCount).map { band ->
                    readAudioEffectValue("equalizer band level for band $band") {
                        eq.getBandLevel(band.toShort()).toInt()
                    } ?: 0
                }

            val encoded = encodeBandLevelsMb(levels)
            if (encoded.isBlank()) return@launch

            ioScope.launch {
                dataStore.edit { prefs ->
                    prefs[EqualizerEnabledKey] = true
                    prefs[EqualizerBandLevelsMbKey] = encoded
                    prefs[EqualizerSelectedProfileIdKey] = "system:$presetIndex"
                }
            }
        }
    }
}
