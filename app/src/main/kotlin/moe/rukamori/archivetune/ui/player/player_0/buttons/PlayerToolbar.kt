/*
 * Sudoic (2026) | InterTune-style minimalist Full Player Toolbar
 * SPDX-License-Identifier: GPL-3.0
 */

package moe.rukamori.archivetune.ui.player.player_0.buttons

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.ui.haptics.rememberYumaHaptics
import moe.rukamori.archivetune.ui.menu.rememberCastPlayerMenuAction
import moe.rukamori.archivetune.ui.state.PlayerUiState
import moe.rukamori.archivetune.ui.theme.LocalArchiveTuneFontFamily
import moe.rukamori.archivetune.ui.theme.interTuneFrostedSegment
import moe.rukamori.archivetune.ui.theme.rememberPlayerGlassSpec

@Composable
fun PlayerToolbar(
    onCollapseClick: () -> Unit,
    onMoreClick: () -> Unit,
    onTimerBadgeClick: () -> Unit,
    modifier: Modifier = Modifier,
    state: PlayerUiState,
    onBackgroundStyleChanged: (Boolean) -> Unit,
    hasUpdate: Boolean = false,
    enabled: Boolean = true,
    colorScheme: ColorScheme = MaterialTheme.colorScheme,
) {
    val haptics = rememberYumaHaptics()
    val playerGlass = rememberPlayerGlassSpec()
    val castAction = rememberCastPlayerMenuAction()

    val collapseInteractionSource = remember { MutableInteractionSource() }
    val collapsePressed by collapseInteractionSource.collectIsPressedAsState()
    val collapseScale by animateFloatAsState(
        targetValue = if (collapsePressed) 0.90f else 1f,
        animationSpec = spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMedium),
        label = "CollapseButtonBounce",
    )

    val moreInteractionSource = remember { MutableInteractionSource() }
    val morePressed by moreInteractionSource.collectIsPressedAsState()
    val moreScale by animateFloatAsState(
        targetValue = if (morePressed) 0.90f else 1f,
        animationSpec = spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMedium),
        label = "MoreButtonBounce",
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(52.dp),
    ) {
        if (!state.isImmersiveEnabled) {
            val subtitle = state.queueTitle?.takeIf { it.isNotBlank() } ?: state.album?.takeIf { it.isNotBlank() }

            // Clean centered InterTune-style drag handle + subtle album/queue label (no bulky bordered box)
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = if (castAction != null) 96.dp else 56.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Box(
                    modifier = Modifier
                        .width(36.dp)
                        .height(4.dp)
                        .background(Color.White.copy(alpha = 0.32f), CircleShape),
                )
                if (subtitle != null) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = subtitle,
                        color = Color.White.copy(alpha = 0.78f),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        fontFamily = LocalArchiveTuneFontFamily.current,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Left frosted Collapse circle
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .graphicsLayer {
                        scaleX = if (enabled) collapseScale else 1f
                        scaleY = if (enabled) collapseScale else 1f
                    }
                    .size(40.dp)
                    .interTuneFrostedSegment(
                        glass = playerGlass,
                        shape = CircleShape,
                        containerColor = Color.White.copy(alpha = 0.14f),
                        filled = false,
                        idleTintColor = Color.White,
                    )
                    .then(
                        if (enabled) {
                            Modifier.clickable(
                                interactionSource = collapseInteractionSource,
                                indication = null,
                            ) {
                                onCollapseClick()
                            }
                        } else {
                            Modifier
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_collapse),
                    contentDescription = stringResource(R.string.collapse_player),
                    modifier = Modifier.size(20.dp),
                )
            }

            // Right frosted Cast + More circles
            Row(
                modifier = Modifier.align(Alignment.CenterEnd),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            ) {
                if (castAction != null) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .interTuneFrostedSegment(
                                glass = playerGlass,
                                shape = CircleShape,
                                containerColor = Color.White.copy(alpha = 0.14f),
                                filled = false,
                                idleTintColor = Color.White,
                            )
                            .then(
                                if (enabled) {
                                    Modifier.clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                    ) {
                                        haptics.click()
                                        castAction.onClick()
                                    }
                                } else {
                                    Modifier
                                },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        castAction.icon()
                    }
                }

                Box(
                    modifier = Modifier
                        .graphicsLayer {
                            scaleX = if (enabled) moreScale else 1f
                            scaleY = if (enabled) moreScale else 1f
                        }
                        .size(40.dp)
                        .interTuneFrostedSegment(
                            glass = playerGlass,
                            shape = CircleShape,
                            containerColor = Color.White.copy(alpha = 0.14f),
                            filled = false,
                            idleTintColor = Color.White,
                        )
                        .then(
                            if (enabled) {
                                Modifier.clickable(
                                    interactionSource = moreInteractionSource,
                                    indication = null,
                                ) {
                                    haptics.click()
                                    onMoreClick()
                                }
                            } else {
                                Modifier
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(modifier = Modifier.size(24.dp)) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_more),
                            contentDescription = stringResource(R.string.more_options),
                            modifier = Modifier
                                .size(20.dp)
                                .align(Alignment.Center),
                        )
                        if (hasUpdate) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .align(Alignment.TopEnd)
                                    .background(colorScheme.error, RoundedCornerShape(50)),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SleepTimerTopBadge(
    state: PlayerUiState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colorScheme: ColorScheme = MaterialTheme.colorScheme,
) {
    val totalSecs = state.sleepTimerRemainingSeconds
    if (totalSecs == null || totalSecs <= 0) return

    val text = remember(totalSecs) {
        val m = totalSecs / 60
        val s = totalSecs % 60
        "%02d:%02d".format(m, s)
    }

    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) 0.90f else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium),
        label = "BadgeBounce",
    )

    val playerGlass = rememberPlayerGlassSpec()

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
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
            ),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .interTuneFrostedSegment(
                    glass = playerGlass,
                    shape = CircleShape,
                    containerColor = MaterialTheme.colorScheme.tertiary,
                    filled = true,
                )
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(id = R.drawable.ic_sleep_timer),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onTertiary,
                modifier = Modifier.size(13.dp),
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = text,
                color = MaterialTheme.colorScheme.onTertiary,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = LocalArchiveTuneFontFamily.current,
            )
        }
    }
}
