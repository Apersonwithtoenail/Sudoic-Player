/*
 * Sudoic (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.ui.screens.settings.player

import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.OfflineModeKey
import moe.rukamori.archivetune.constants.SmartTasteEnabledKey
import moe.rukamori.archivetune.ui.component.PreferenceEntry
import moe.rukamori.archivetune.ui.component.PreferenceGroup
import moe.rukamori.archivetune.ui.component.SwitchPreference
import moe.rukamori.archivetune.utils.OfflineModeState
import moe.rukamori.archivetune.utils.rememberPreference

@Composable
internal fun PlayerAudioSection(
    state: PlayerSettingsUiState,
    actions: PlayerSettingsUiActions,
    modifier: Modifier = Modifier,
) {
    val (offlineMode, setOfflineMode) = rememberPreference(OfflineModeKey, defaultValue = false)
    val (smartTaste, setSmartTaste) = rememberPreference(SmartTasteEnabledKey, defaultValue = true)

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
                icon = { Icon(painterResource(R.drawable.volume_up), null) },
                checked = state.audioNormalization,
                onCheckedChange = actions.onAudioNormalizationChange,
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
