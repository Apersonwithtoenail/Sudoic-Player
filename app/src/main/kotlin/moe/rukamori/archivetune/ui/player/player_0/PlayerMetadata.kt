/*
 * Sudoic (2026) | InterTune Connected Title + Share/Like pill bar
 * SPDX-License-Identifier: GPL-3.0
 */

package moe.rukamori.archivetune.ui.player.player_0

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.ui.component.MarqueeText
import moe.rukamori.archivetune.ui.haptics.rememberYumaHaptics
import moe.rukamori.archivetune.ui.player.player_0.buttons.PlayerAction
import moe.rukamori.archivetune.ui.state.PlayerUiState
import moe.rukamori.archivetune.ui.theme.LocalArchiveTuneFontFamily
import moe.rukamori.archivetune.ui.theme.interTuneConnectedShape
import moe.rukamori.archivetune.ui.theme.interTuneFrostedSegment
import moe.rukamori.archivetune.ui.theme.rememberPlayerGlassSpec

@Composable
fun PlayerMetadata(
    title: String,
    artist: String,
    state: PlayerUiState,
    onAction: (PlayerAction) -> Unit,
    modifier: Modifier = Modifier,
    onMoreClick: () -> Unit = {},
    isVisible: Boolean = true,
    enabled: Boolean = true,
    likeFractionProvider: (() -> Float)? = null,
    likeEnabled: Boolean = true,
) {
    val haptics = rememberYumaHaptics()
    val playerGlass = rememberPlayerGlassSpec()

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
            horizontalAlignment = Alignment.Start,
        ) {
            var lastTrackClickTime by remember { mutableLongStateOf(0L) }
            val trackInteraction = remember { MutableInteractionSource() }
            val isTrackPressed by trackInteraction.collectIsPressedAsState()
            val trackScale by animateFloatAsState(
                targetValue = if (isTrackPressed) 0.97f else 1f,
                animationSpec = tween(120),
                label = "TrackClickBounce",
            )

            Box(
                modifier = Modifier
                    .graphicsLayer {
                        scaleX = if (enabled) trackScale else 1f
                        scaleY = if (enabled) trackScale else 1f
                        transformOrigin = TransformOrigin(0f, 0.5f)
                    }
                    .clip(RoundedCornerShape(4.dp))
                    .then(
                        if (enabled) {
                            Modifier.clickable(
                                interactionSource = trackInteraction,
                                indication = null,
                            ) {
                                val now = System.currentTimeMillis()
                                if (now - lastTrackClickTime > 450L) {
                                    lastTrackClickTime = now
                                    onAction(PlayerAction.OpenAlbum)
                                }
                            }
                        } else {
                            Modifier
                        },
                    ),
            ) {
                MarqueeText(
                    text = title,
                    style = TextStyle(
                        color = Color.White,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = LocalArchiveTuneFontFamily.current,
                    ),
                    maxLines = 1,
                    modifier = Modifier,
                    isVisible = isVisible,
                )
            }

            var lastArtistClickTime by remember { mutableLongStateOf(0L) }
            val artistInteraction = remember { MutableInteractionSource() }
            val isArtistPressed by artistInteraction.collectIsPressedAsState()
            val artistScale by animateFloatAsState(
                targetValue = if (isArtistPressed) 0.97f else 1f,
                animationSpec = tween(120),
                label = "ArtistClickBounce",
            )

            Box(
                modifier = Modifier
                    .padding(top = 2.dp)
                    .graphicsLayer {
                        scaleX = if (enabled) artistScale else 1f
                        scaleY = if (enabled) artistScale else 1f
                        transformOrigin = TransformOrigin(0f, 0.5f)
                    }
                    .clip(RoundedCornerShape(4.dp))
                    .then(
                        if (enabled) {
                            Modifier.clickable(
                                interactionSource = artistInteraction,
                                indication = null,
                            ) {
                                val now = System.currentTimeMillis()
                                if (now - lastArtistClickTime > 450L) {
                                    lastArtistClickTime = now
                                    onAction(PlayerAction.OpenArtist)
                                }
                            }
                        } else {
                            Modifier
                        },
                    ),
            ) {
                MarqueeText(
                    text = artist,
                    style = TextStyle(
                        color = Color.White.copy(alpha = 0.78f),
                        fontSize = 15.sp,
                        fontFamily = LocalArchiveTuneFontFamily.current,
                    ),
                    maxLines = 1,
                    modifier = Modifier,
                    isVisible = isVisible,
                )
            }
        }

        // InterTune's signature Connected frosted-glass [ Share | Like ] pair beside the title
        val resolvedLikeEnabled = enabled && likeEnabled
        Row(
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.graphicsLayer {
                if (likeFractionProvider != null) {
                    val p = (likeFractionProvider.invoke() / 0.45f).coerceIn(0f, 1f)
                    alpha = (1f - p).coerceIn(0f, 1f)
                }
            },
        ) {
            // Segment 1: Share
            val shareInteraction = remember { MutableInteractionSource() }
            val sharePressed by shareInteraction.collectIsPressedAsState()
            val shareScale by animateFloatAsState(
                targetValue = if (sharePressed) 0.92f else 1f,
                label = "ShareBounce",
            )
            Box(
                modifier = Modifier
                    .width(44.dp)
                    .height(40.dp)
                    .graphicsLayer {
                        scaleX = if (resolvedLikeEnabled) shareScale else 1f
                        scaleY = if (resolvedLikeEnabled) shareScale else 1f
                    }
                    .interTuneFrostedSegment(
                        glass = playerGlass,
                        shape = interTuneConnectedShape(first = true, last = false),
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        filled = false,
                        idleTintColor = Color.White,
                    )
                    .then(
                        if (resolvedLikeEnabled) {
                            Modifier.clickable(
                                interactionSource = shareInteraction,
                                indication = null,
                            ) {
                                haptics.click()
                                onAction(PlayerAction.Share)
                            }
                        } else {
                            Modifier
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(id = R.drawable.ic_share),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(20.dp),
                )
            }

            // Segment 2: Like ♥
            var lastLikeClickTime by remember { mutableLongStateOf(0L) }
            val likeInteraction = remember { MutableInteractionSource() }
            val likePressed by likeInteraction.collectIsPressedAsState()
            val likeScale by animateFloatAsState(
                targetValue = if (likePressed) 0.90f else 1f,
                label = "LikeBounce",
            )
            Box(
                modifier = Modifier
                    .width(44.dp)
                    .height(40.dp)
                    .graphicsLayer {
                        scaleX = if (resolvedLikeEnabled) likeScale else 1f
                        scaleY = if (resolvedLikeEnabled) likeScale else 1f
                    }
                    .interTuneFrostedSegment(
                        glass = playerGlass,
                        shape = interTuneConnectedShape(first = false, last = !state.isImmersiveEnabled),
                        containerColor = MaterialTheme.colorScheme.primary,
                        filled = state.isLiked,
                        idleTintColor = Color.White,
                    )
                    .then(
                        if (resolvedLikeEnabled) {
                            Modifier.clickable(
                                interactionSource = likeInteraction,
                                indication = null,
                            ) {
                                val now = System.currentTimeMillis()
                                if (now - lastLikeClickTime > 450L) {
                                    lastLikeClickTime = now
                                    haptics.click()
                                    onAction(PlayerAction.Like)
                                }
                            }
                        } else {
                            Modifier
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(id = if (state.isLiked) R.drawable.ic_heart_filled else R.drawable.ic_heart_outline),
                    contentDescription = null,
                    tint = if (state.isLiked) MaterialTheme.colorScheme.onPrimary else Color.White,
                    modifier = Modifier.size(21.dp),
                )
            }

            // Optional 3rd segment in immersive mode: More ⋮
            if (state.isImmersiveEnabled) {
                Box(
                    modifier = Modifier
                        .width(44.dp)
                        .height(40.dp)
                        .interTuneFrostedSegment(
                            glass = playerGlass,
                            shape = interTuneConnectedShape(first = false, last = true),
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            filled = false,
                            idleTintColor = Color.White,
                        )
                        .then(
                            if (enabled) {
                                Modifier.clickable {
                                    haptics.click()
                                    onMoreClick()
                                }
                            } else {
                                Modifier
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_more),
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}
