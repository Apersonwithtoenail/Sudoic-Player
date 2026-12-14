/*
 * Sudoic (2026) | InterTune Airy Transport Row + Morphing Squircle Play/Pause Button
 * SPDX-License-Identifier: GPL-3.0
 */

package moe.rukamori.archivetune.ui.player.player_0

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.ui.haptics.rememberYumaHaptics
import moe.rukamori.archivetune.ui.player.player_0.buttons.PlayerAction
import moe.rukamori.archivetune.ui.state.PlayerUiState
import moe.rukamori.archivetune.ui.utils.bounceClick

private val OuterButtonSize = 44.dp
private val OuterIconSize = 24.dp
private val SkipButtonSize = 48.dp
private val SkipIconSize = 36.dp
private val PlayButtonSize = 72.dp
private val PlayIconSize = 40.dp

@Composable
fun PlayerTransportControls(
    state: PlayerUiState,
    isPlaying: Boolean,
    vibrantColor: Color,
    slideOffset: () -> Float,
    onAction: (PlayerAction) -> Unit,
    modifier: Modifier = Modifier,
    isLarge: Boolean = true,
    enabled: Boolean = true,
) {
    val haptics = rememberYumaHaptics()

    val primaryColor = MaterialTheme.colorScheme.primary
    val onPrimaryColor = MaterialTheme.colorScheme.onPrimary

    val animatedAccentColor by animateColorAsState(
        targetValue = if (vibrantColor == Color.Transparent) primaryColor else vibrantColor,
        animationSpec = tween(450),
        label = "AccentPaletteColor",
    )

    // InterTune's signature morphing Play/Pause button: 36dp circle when paused -> 18dp squircle when playing!
    val playPauseCorner by animateDpAsState(
        targetValue = if (isPlaying) 18.dp else 36.dp,
        animationSpec = tween(durationMillis = 120, easing = LinearEasing),
        label = "InterTunePlayMorphCorner",
    )

    val playPauseIcon = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow

    val isShuffleActive = state.shuffleState != "off"
    val shuffleIcon = when (state.shuffleState) {
        "smart" -> R.drawable.ic_shuffle_mix
        else -> R.drawable.ic_shuffle
    }

    val isRepeatActive = state.repeatState != "off"
    val repeatIcon = when (state.repeatState) {
        "one" -> R.drawable.ic_repeat_one
        "all", "on" -> R.drawable.ic_repeat_on
        else -> R.drawable.ic_repeat
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .graphicsLayer {
                val offset = slideOffset()
                translationY = 64f * (1f - offset)
                alpha = if (offset > 0.3f) ((offset - 0.3f) / 0.7f) else 0f
            },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 1. Shuffle (InterTune lit rounded box when active)
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(OuterButtonSize)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (isShuffleActive) Color.White.copy(alpha = 0.22f) else Color.Transparent,
                        )
                        .bounceClick(pressedScale = 0.90f, enabled = enabled) {
                            haptics.click()
                            onAction(PlayerAction.Shuffle)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        painter = painterResource(id = shuffleIcon),
                        contentDescription = stringResource(R.string.shuffle),
                        modifier = Modifier.size(OuterIconSize),
                        colorFilter = ColorFilter.tint(
                            if (isShuffleActive) Color.White else Color.White.copy(alpha = 0.65f),
                        ),
                    )
                }
            }

            // 2. Previous
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(SkipButtonSize)
                        .clip(CircleShape)
                        .bounceClick(pressedScale = 0.88f, enabled = enabled) {
                            haptics.click()
                            onAction(PlayerAction.Previous)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        painter = rememberVectorPainter(Icons.Rounded.SkipPrevious),
                        contentDescription = stringResource(R.string.previous_track),
                        modifier = Modifier.size(SkipIconSize),
                        colorFilter = ColorFilter.tint(Color.White),
                    )
                }
            }

            Spacer(Modifier.width(8.dp))

            // 3. InterTune Morphing Squircle / Circle Play-Pause Button
            Box(
                modifier = Modifier
                    .size(PlayButtonSize)
                    .clip(RoundedCornerShape(playPauseCorner))
                    .background(animatedAccentColor)
                    .bounceClick(pressedScale = 0.92f, enabled = enabled) {
                        if (!state.isLoading) {
                            haptics.click()
                            onAction(PlayerAction.PlayPause)
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                if (state.isLoading) {
                    CircularWavyProgressIndicator(
                        modifier = Modifier.size(34.dp),
                        color = onPrimaryColor,
                    )
                } else {
                    Image(
                        painter = rememberVectorPainter(playPauseIcon),
                        contentDescription = stringResource(R.string.play_pause),
                        modifier = Modifier.size(PlayIconSize),
                        colorFilter = ColorFilter.tint(Color(0xFF121212)),
                    )
                }
            }

            Spacer(Modifier.width(8.dp))

            // 4. Next
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(SkipButtonSize)
                        .clip(CircleShape)
                        .bounceClick(pressedScale = 0.88f, enabled = enabled) {
                            haptics.click()
                            onAction(PlayerAction.Next)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        painter = rememberVectorPainter(Icons.Rounded.SkipNext),
                        contentDescription = stringResource(R.string.next_track),
                        modifier = Modifier.size(SkipIconSize),
                        colorFilter = ColorFilter.tint(Color.White),
                    )
                }
            }

            // 5. Repeat (InterTune lit rounded box when active)
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(OuterButtonSize)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (isRepeatActive) Color.White.copy(alpha = 0.22f) else Color.Transparent,
                        )
                        .bounceClick(pressedScale = 0.90f, enabled = enabled) {
                            haptics.click()
                            onAction(PlayerAction.Repeat)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        painter = painterResource(id = repeatIcon),
                        contentDescription = stringResource(R.string.repeat),
                        modifier = Modifier.size(OuterIconSize),
                        colorFilter = ColorFilter.tint(
                            if (isRepeatActive) Color.White else Color.White.copy(alpha = 0.65f),
                        ),
                    )
                }
            }
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF121212)
@Composable
private fun PlayerTransportControlsPreview() {
    PlayerTransportControls(
        state = PlayerUiState(),
        isPlaying = true,
        vibrantColor = Color(0xFFFFEB3B),
        slideOffset = { 1f },
        onAction = {},
    )
}
