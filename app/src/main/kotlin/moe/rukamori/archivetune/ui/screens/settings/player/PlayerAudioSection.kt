/*
 * Sudoic (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.ui.screens.settings.player

import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.AudioNormalizationAdaptiveKey
import moe.rukamori.archivetune.constants.AudioNormalizationTargetLufsKey
import moe.rukamori.archivetune.constants.OfflineModeKey
import moe.rukamori.archivetune.constants.SmartTasteEnabledKey
import moe.rukamori.archivetune.ui.component.EnumListPreference
import moe.rukamori.archivetune.ui.component.PreferenceEntry
import moe.rukamori.archivetune.ui.component.PreferenceGroup
import moe.rukamori.archivetune.ui.component.SwitchPreference
import moe.rukamori.archivetune.utils.OfflineModeState
import moe.rukamori.archivetune.utils.rememberPreference
import kotlin.math.abs

internal enum class LoudnessTargetPreset(
    val lufs: Float,
    val label: String,
) {
    REPLAYGAIN_18(-18f, "-18 LUFS (ReplayGain / Audiophile)"),
    STREAMING_14(-14f, "-14 LUFS (Streaming Default)"),
    LOUD_11(-11f, "-11 LUFS (Loud / Club)"),
    ;

    companion object {
        fun fromLufs(value: Float): LoudnessTargetPreset =
            entries.minByOrNull { abs(it.lufs - value) } ?: STREAMING_14
    }
}

@Composable
internal fun PlayerAudioSection(
    state: PlayerSettingsUiState,
    actions: PlayerSettingsUiActions,
    modifier: Modifier = Modifier,
) {
    val (offlineMode, setOfflineMode) = rememberPreference(OfflineModeKey, defaultValue = false)
    val (smartTaste, setSmartTaste) = rememberPreference(SmartTasteEnabledKey, defaultValue = true)
    val (targetLufs, setTargetLufs) = rememberPreference(AudioNormalizationTargetLufsKey, defaultValue = -14f)
    val (adaptiveLoudness, setAdaptiveLoudness) = rememberPreference(AudioNormalizationAdaptiveKey, defaultValue = true)
    val selectedLoudnessPreset = remember(targetLufs) { LoudnessTargetPreset.fromLufs(targetLufs) }

    PreferenceGroup(
        title = stringResource(R.string.player_and_audio),
        modifier = modifier,
    ) {
        item {
            SwitchPreference(
                title = { Text("Offline Mode") },
                description = "Stop all background network traffic and play only local & downloaded music",
                icon = { Icon(painterResource(R.drawable.offline), null) },
                checked = offlineMode,
                onCheckedChange = { enabled ->
                    OfflineModeState.setOffline(enabled)
                    setOfflineMode(enabled)
                },
            )
        }
        item {
            SwitchPreference(
                title = { Text("On-Device Smart Taste") },
                description = "Learn from skips, completions, likes, and time of day locally to rank Quick Picks",
                icon = { Icon(painterResource(R.drawable.auto_awesome), null) },
                checked = smartTaste,
                onCheckedChange = setSmartTaste,
            )
        }
        item {
            SwitchPreference(
                title = { Text(stringResource(R.string.skip_silence)) },
                icon = { Icon(painterResource(R.drawable.skip_next), null) },
                checked = state.skipSilence,
                onCheckedChange = actions.onSkipSilenceChange,
            )
        }
        item {
            SwitchPreference(
                title = { Text(stringResource(R.string.audio_normalization)) },
                description = "ReplayGain & EBU R128 loudness leveling across streams and local files",
                icon = { Icon(painterResource(R.drawable.volume_up), null) },
                checked = state.audioNormalization,
                onCheckedChange = actions.onAudioNormalizationChange,
            )
        }
        item(visible = state.audioNormalization) {
            EnumListPreference(
                title = { Text("Loudness Target (EBU R128 / ReplayGain)") },
                icon = { Icon(painterResource(R.drawable.tune), null) },
                selectedValue = selectedLoudnessPreset,
                onValueSelected = { preset -> setTargetLufs(preset.lufs) },
                valueText = { it.label },
            )
        }
        item(visible = state.audioNormalization) {
            SwitchPreference(
                title = { Text("Adaptive Leveling for Local Tracks") },
                description = "Real-time EBU R128 RMS leveling when a track has no loudness metadata",
                icon = { Icon(painterResource(R.drawable.waves), null) },
                checked = adaptiveLoudness,
                onCheckedChange = setAdaptiveLoudness,
            )
        }
        item {
            PreferenceEntry(
                title = { Text(stringResource(R.string.equalizer)) },
                icon = { Icon(painterResource(R.drawable.equalizer), null) },
                onClick = actions.onEqualizerClick,
                showChevron = true,
            )
        }
    }
}
