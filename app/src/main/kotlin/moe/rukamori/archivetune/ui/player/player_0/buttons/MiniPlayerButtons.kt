/*
 * Sudoic (2026) | InterTune-style borderless MiniPlayer transport icons
 * SPDX-License-Identifier: GPL-3.0
 */

package moe.rukamori.archivetune.ui.player.player_0.buttons

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.ui.state.PlayerUiState
import moe.rukamori.archivetune.ui.utils.bounceClick

private val SideBoxNormal = 38.dp
private val SideBoxLarge = 56.dp
private val SideIconNormal = 24.dp
private val SideIconLarge = 32.dp
private val CenterBoxNormal = 42.dp
private val CenterBoxLarge = 72.dp
private val CenterIconNormal = 28.dp
private val CenterIconLarge = 40.dp
private val PlayOffsetLarge = 2.dp
private val ButtonSpacing = 2.dp
private const val PressedScale = 0.88f

@Composable
fun MiniPlayerButtons(
    state: PlayerUiState,
    onAction: (PlayerAction) -> Unit,
    modifier: Modifier = Modifier,
    isLarge: Boolean = false,
) {
    val iconColor = MaterialTheme.colorScheme.onSurface
    val sideBoxSize: Dp = if (isLarge) SideBoxLarge else SideBoxNormal
    val sideIconSize: Dp = if (isLarge) SideIconLarge else SideIconNormal
    val centerBoxSize: Dp = if (isLarge) CenterBoxLarge else CenterBoxNormal
    val centerIconSize: Dp = if (isLarge) CenterIconLarge else CenterIconNormal
    val playOffset: Dp = if (!state.isPlaying && isLarge) PlayOffsetLarge else 0.dp

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ButtonSpacing),
    ) {
        Box(
            modifier = Modifier
                .size(sideBoxSize)
                .clip(CircleShape)
                .bounceClick(pressedScale = PressedScale) {
                    onAction(PlayerAction.Previous)
                },
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painter = rememberVectorPainter(Icons.Rounded.SkipPrevious),
                contentDescription = stringResource(R.string.prev),
                modifier = Modifier.size(sideIconSize),
                colorFilter = ColorFilter.tint(iconColor),
            )
        }

        val playPauseIcon = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow
        Box(
            modifier = Modifier
                .size(centerBoxSize)
                .clip(CircleShape)
                .bounceClick(pressedScale = PressedScale) {
                    onAction(PlayerAction.PlayPause)
                },
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painter = rememberVectorPainter(playPauseIcon),
                contentDescription = stringResource(R.string.play_pause),
                modifier = Modifier
                    .size(centerIconSize)
                    .offset(x = playOffset),
                colorFilter = ColorFilter.tint(iconColor),
            )
        }

        Box(
            modifier = Modifier
                .size(sideBoxSize)
                .clip(CircleShape)
                .bounceClick(pressedScale = PressedScale) {
                    onAction(PlayerAction.Next)
                },
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painter = rememberVectorPainter(Icons.Rounded.SkipNext),
                contentDescription = stringResource(R.string.next),
                modifier = Modifier.size(sideIconSize),
                colorFilter = ColorFilter.tint(iconColor),
            )
        }
    }
}
