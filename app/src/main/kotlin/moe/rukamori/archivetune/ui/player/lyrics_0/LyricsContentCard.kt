/*
 * Sudoic (2026) | InterTune Optical Frosted Lyrics Overlay + Morphing Play/Pause Squircle
 * SPDX-License-Identifier: GPL-3.0
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package moe.rukamori.archivetune.ui.player.lyrics_0

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.StateFlow
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.ShowLyricsPlayerControlsKey
import moe.rukamori.archivetune.ui.component.lyrics.LyricsEnhanced
import moe.rukamori.archivetune.ui.player.player_0.PlayerSeekBar
import moe.rukamori.archivetune.ui.player.player_0.buttons.PlayerAction
import moe.rukamori.archivetune.ui.state.PlayerUiState
import moe.rukamori.archivetune.ui.theme.LocalYumaColors
import moe.rukamori.archivetune.ui.theme.darkYumaColorScheme
import moe.rukamori.archivetune.ui.theme.interTuneFrostedSegment
import moe.rukamori.archivetune.ui.theme.rememberPlayerGlassSpec
import moe.rukamori.archivetune.ui.theme.transparentIconShadow
import moe.rukamori.archivetune.ui.utils.bounceClick
import moe.rukamori.archivetune.utils.rememberPreference

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LyricsContentCard(
    state: PlayerUiState,
    animateProgressProvider: () -> Float,
    playbackProgress: StateFlow<Long>,
    modifier: Modifier = Modifier,
    onAction: (PlayerAction) -> Unit,
    onSeek: (Float) -> Unit,
    onSeekStarted: () -> Unit,
    onSearchClick: () -> Unit = {},
    lazyListState: LazyListState = rememberLazyListState(),
    onLineClick: (Long) -> Unit = {},
    isReadyToParse: Boolean = true,
    isVisible: Boolean = true,
) {
    val (showPlayerControls) = rememberPreference(ShowLyricsPlayerControlsKey, defaultValue = true)
    val playerGlass = rememberPlayerGlassSpec()

    Box(modifier = modifier.fillMaxSize()) {
        LyricsEnhanced(
            sliderPositionProvider = { null },
            lyricsSyncOffset = state.lyricsSyncOffset,
            textColorOverride = Color.White,
            isReadyToParse = isReadyToParse,
            isLyricsVisible = isVisible,
            lazyListState = lazyListState,
            modifier = Modifier.fillMaxSize(),
        )

        if (showPlayerControls) {
            val animatedAccentColor by animateColorAsState(
                targetValue = Color(state.vibrantColor),
                animationSpec = tween(500),
                label = "LyricsTransportAccent",
            )
            val playButtonCorner by animateDpAsState(
                targetValue = if (state.isPlaying) 18.dp else 32.dp,
                animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow),
                label = "LyricsPlayMorphCorner",
            )

            Box(
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 18.dp, vertical = 20.dp)
                        .fillMaxWidth()
                        .layout { measurable, constraints ->
                            val placeable = measurable.measure(constraints)
                            if (animateProgressProvider() >= 0.05f) {
                                layout(placeable.width, placeable.height) {
                                    placeable.placeRelative(0, 0)
                                }
                            } else {
                                layout(0, 0) {}
                            }
                        }
                        .graphicsLayer {
                            val progress = animateProgressProvider()
                            alpha = progress
                            scaleX = 0.90f + (0.10f * progress)
                            scaleY = 0.90f + (0.10f * progress)
                            translationY = 36f * (1f - progress)
                        }
                        .interTuneFrostedSegment(
                            glass = playerGlass,
                            shape = RoundedCornerShape(28.dp),
                            containerColor = Color.Black.copy(alpha = 0.34f),
                            filled = false,
                            idleTintColor = Color.White,
                        )
                        .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                val darkScheme = darkColorScheme()
                MaterialTheme(colorScheme = darkScheme) {
                    CompositionLocalProvider(
                        LocalContentColor provides Color.White,
                        LocalYumaColors provides darkYumaColorScheme(darkScheme),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            PlayerSeekBar(
                                state = state,
                                playbackProgress = playbackProgress,
                                durationMs = state.durationMs,
                                vibrantColor = Color(state.vibrantColor),
                                slideOffset = { 1f },
                                onSeek = onSeek,
                                onSeekStarted = onSeekStarted,
                                isVisible = isVisible,
                            )

                            Row(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 24.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val playPauseIcon = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow

                                Box(
                                    modifier =
                                        Modifier
                                            .bounceClick(pressedScale = 0.90f) {
                                                onAction(PlayerAction.Previous)
                                            }
                                            .size(48.dp)
                                            .transparentIconShadow(alpha = 0.1f, shadowRadius = 15.dp)
                                            .clip(CircleShape),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Image(
                                        painter = rememberVectorPainter(Icons.Rounded.SkipPrevious),
                                        contentDescription = stringResource(R.string.previous_track),
                                        modifier = Modifier.size(34.dp),
                                        colorFilter = ColorFilter.tint(Color.White),
                                    )
                                }

                                Box(
                                    modifier =
                                        Modifier
                                            .bounceClick(pressedScale = 0.92f) {
                                                if (!state.isLoading) onAction(PlayerAction.PlayPause)
                                            }
                                            .size(62.dp)
                                            .clip(RoundedCornerShape(playButtonCorner))
                                            .background(animatedAccentColor),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (state.isLoading) {
                                        CircularWavyProgressIndicator(
                                            modifier = Modifier.size(38.dp),
                                            color = Color(0xFF121212),
                                        )
                                    } else {
                                        Image(
                                            painter = rememberVectorPainter(playPauseIcon),
                                            contentDescription = stringResource(R.string.play_pause),
                                            modifier = Modifier.size(42.dp),
                                            colorFilter = ColorFilter.tint(Color(0xFF121212)),
                                        )
                                    }
                                }

                                Box(
                                    modifier =
                                        Modifier
                                            .bounceClick(pressedScale = 0.90f) {
                                                onAction(PlayerAction.Next)
                                            }
                                            .size(48.dp)
                                            .transparentIconShadow(alpha = 0.1f, shadowRadius = 15.dp)
                                            .clip(CircleShape),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Image(
                                        painter = rememberVectorPainter(Icons.Rounded.SkipNext),
                                        contentDescription = stringResource(R.string.next_track),
                                        modifier = Modifier.size(34.dp),
                                        colorFilter = ColorFilter.tint(Color.White),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
