/*
 * Sudoic (2026) | InterTune Connected Bottom Quick-Action Row
 * [ Queue | Lyrics | EQ | Sleep Timer | More ]
 * SPDX-License-Identifier: GPL-3.0
 */

package moe.rukamori.archivetune.ui.player.player_0.buttons

import android.content.Intent
import android.media.audiofx.AudioEffect
import android.widget.Toast
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.audiodsp.TenBandEqAudioProcessor
import moe.rukamori.archivetune.constants.EqualizerEnabledKey
import moe.rukamori.archivetune.constants.EqualizerReverbMixKey
import moe.rukamori.archivetune.constants.EqualizerSpatialModeKey
import moe.rukamori.archivetune.constants.EqualizerVolumeBoostPercentKey
import moe.rukamori.archivetune.ui.haptics.rememberYumaHaptics
import moe.rukamori.archivetune.ui.main.LocalPlayerConnection
import moe.rukamori.archivetune.ui.menu.EqualizerDialog
import moe.rukamori.archivetune.ui.state.PlayerUiState
import moe.rukamori.archivetune.ui.theme.GlassSpec
import moe.rukamori.archivetune.ui.theme.interTuneConnectedShape
import moe.rukamori.archivetune.ui.theme.interTuneFrostedSegment
import moe.rukamori.archivetune.ui.theme.rememberPlayerGlassSpec
import moe.rukamori.archivetune.utils.rememberPreference

@Composable
fun PlayerBottomBar(
    state: PlayerUiState,
    onAction: (PlayerAction) -> Unit,
    onOpenQueue: () -> Unit = {},
    onOpenSleepTimer: () -> Unit = {},
    onOpenMore: () -> Unit = {},
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colorScheme: ColorScheme = MaterialTheme.colorScheme,
) {
    val context = LocalContext.current
    val haptics = rememberYumaHaptics()
    val playerConnection = LocalPlayerConnection.current
    val playerGlass = rememberPlayerGlassSpec()

    val (eqEnabled) = rememberPreference(EqualizerEnabledKey, defaultValue = false)
    val (volumeBoostPercent) = rememberPreference(
        EqualizerVolumeBoostPercentKey,
        defaultValue = TenBandEqAudioProcessor.MIN_VOLUME_BOOST_PERCENT,
    )
    val (spatialMode) = rememberPreference(
        EqualizerSpatialModeKey,
        defaultValue = TenBandEqAudioProcessor.SPATIAL_MODE_OFF,
    )
    val (reverbMix) = rememberPreference(
        EqualizerReverbMixKey,
        defaultValue = TenBandEqAudioProcessor.DEFAULT_REVERB_MIX,
    )
    val hasActiveDsp = eqEnabled ||
        volumeBoostPercent > TenBandEqAudioProcessor.MIN_VOLUME_BOOST_PERCENT ||
        spatialMode != TenBandEqAudioProcessor.SPATIAL_MODE_OFF ||
        reverbMix > 0

    var showEqDialog by remember { mutableStateOf(false) }

    if (showEqDialog) {
        EqualizerDialog(
            onDismiss = { showEqDialog = false },
            openSystemEqualizer = {
                try {
                    val intent = Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL).apply {
                        playerConnection?.localPlayer?.audioSessionId?.let { extra ->
                            putExtra(AudioEffect.EXTRA_AUDIO_SESSION, extra)
                        }
                        putExtra(AudioEffect.EXTRA_PACKAGE_NAME, context.packageName)
                        putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC)
                    }
                    if (intent.resolveActivity(context.packageManager) != null) {
                        context.startActivity(intent)
                    } else {
                        Toast.makeText(
                            context,
                            context.getString(R.string.system_equalizer_not_found),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                } catch (_: Exception) {
                    Toast.makeText(
                        context,
                        context.getString(R.string.system_equalizer_not_found),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            },
        )
    }

    val sleepSecs = state.sleepTimerRemainingSeconds
    val sleepActive = sleepSecs != null && sleepSecs > 0
    val sleepLabel = remember(sleepSecs) {
        if (sleepSecs != null && sleepSecs > 0) {
            "%02d:%02d".format(sleepSecs / 60, sleepSecs % 60)
        } else {
            null
        }
    }

    // InterTune Connected Quick-Action Row: 5 seamless frosted-glass segments
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 1. Queue
        InterTuneQuickSegment(
            iconRes = R.drawable.queue_music,
            shape = interTuneConnectedShape(first = true, last = false),
            filled = false,
            containerColor = colorScheme.primary,
            contentColor = Color.White,
            glass = playerGlass,
            enabled = enabled,
            onClick = {
                haptics.click()
                onOpenQueue()
            },
        )

        // 2. Lyrics
        InterTuneQuickSegment(
            iconRes = R.drawable.lyrics,
            shape = interTuneConnectedShape(first = false, last = false),
            filled = state.isLyricsVisible,
            containerColor = colorScheme.primary,
            contentColor = if (state.isLyricsVisible) colorScheme.onPrimary else Color.White,
            glass = playerGlass,
            enabled = enabled,
            onClick = {
                haptics.click()
                onAction(PlayerAction.Lyrics)
            },
        )

        // 3. Equalizer / 10-Band DSP + AutoEq + Spatial
        InterTuneQuickSegment(
            iconRes = R.drawable.graphic_eq,
            shape = interTuneConnectedShape(first = false, last = false),
            filled = hasActiveDsp,
            containerColor = colorScheme.primary,
            contentColor = if (hasActiveDsp) colorScheme.onPrimary else Color.White,
            glass = playerGlass,
            enabled = enabled,
            onClick = {
                haptics.click()
                showEqDialog = true
            },
        )

        // 4. Sleep Timer (shows live countdown pill when active)
        InterTuneQuickSegment(
            iconRes = R.drawable.ic_sleep_timer,
            label = sleepLabel,
            shape = interTuneConnectedShape(first = false, last = false),
            filled = sleepActive,
            containerColor = colorScheme.tertiary,
            contentColor = if (sleepActive) colorScheme.onTertiary else Color.White,
            glass = playerGlass,
            enabled = enabled,
            onClick = {
                haptics.click()
                onOpenSleepTimer()
            },
        )

        // 5. More / Player Settings & Customization
        InterTuneQuickSegment(
            iconRes = R.drawable.ic_more,
            shape = interTuneConnectedShape(first = false, last = true),
            filled = false,
            containerColor = colorScheme.secondaryContainer,
            contentColor = Color.White,
            glass = playerGlass,
            enabled = enabled,
            onClick = {
                haptics.click()
                onOpenMore()
            },
        )
    }
}

@Composable
private fun InterTuneQuickSegment(
    iconRes: Int,
    shape: Shape,
    filled: Boolean,
    containerColor: Color,
    contentColor: Color,
    glass: GlassSpec?,
    enabled: Boolean,
    label: String? = null,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) 0.92f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium),
        label = "InterTuneQuickSegmentBounce",
    )

    Row(
        modifier = Modifier
            .height(42.dp)
            .widthIn(min = 52.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .interTuneFrostedSegment(
                glass = glass,
                shape = shape,
                containerColor = containerColor,
                filled = filled,
                idleTintColor = Color.White,
            )
            .then(
                if (enabled) {
                    Modifier.clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        onClick = onClick,
                    )
                } else {
                    Modifier
                },
            )
            .padding(horizontal = if (label != null) 12.dp else 14.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(id = iconRes),
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(21.dp),
        )
        if (label != null) {
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                color = contentColor,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
    }
}
