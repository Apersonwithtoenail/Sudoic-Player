/*
 * Sudoic (2026) | InterTune Frosted Glass Lyrics Header with Offline Cache Badge
 * SPDX-License-Identifier: GPL-3.0
 */

package moe.rukamori.archivetune.ui.player.lyrics_0

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.db.entities.LyricsEntity
import moe.rukamori.archivetune.ui.component.MarqueeText
import moe.rukamori.archivetune.ui.main.LocalPlayerConnection
import moe.rukamori.archivetune.ui.player.player_0.CapsuleDefaults
import moe.rukamori.archivetune.ui.player.player_0.OverlayCapsuleShell
import moe.rukamori.archivetune.ui.state.PlayerUiState
import moe.rukamori.archivetune.ui.theme.SoftTextShadow

@Composable
fun LyricsHeader(
    state: PlayerUiState,
    animateProgressProvider: () -> Float,
    onCloseClick: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier,
    isVisible: Boolean = true,
) {
    val playerConnection = LocalPlayerConnection.current
    val currentLyricsFlow = remember(playerConnection) { playerConnection?.currentLyrics }
    val currentLyricsState = currentLyricsFlow?.collectAsState(initial = null)
    val currentLyrics = currentLyricsState?.value
    val isLyricsCachedOffline =
        currentLyrics != null &&
            currentLyrics?.lyrics?.isNotBlank() == true &&
            currentLyrics?.lyrics != LyricsEntity.LYRICS_NOT_FOUND

    val closeInteractionSource = remember { MutableInteractionSource() }
    val closePressed by closeInteractionSource.collectIsPressedAsState()
    val closeScale by animateFloatAsState(
        targetValue = if (closePressed) 0.90f else 1f,
        animationSpec = spring(dampingRatio = 0.55f),
        label = "LyricsCloseScale",
    )

    val moreInteractionSource = remember { MutableInteractionSource() }
    val morePressed by moreInteractionSource.collectIsPressedAsState()
    val moreScale by animateFloatAsState(
        targetValue = if (morePressed) 0.90f else 1f,
        animationSpec = spring(dampingRatio = 0.55f),
        label = "LyricsMoreScale",
    )

    OverlayCapsuleShell(
        isBlurBackgroundEnabled = state.isBlurBackgroundEnabled,
        darkMutedColor = state.darkMutedColor,
        modifier = modifier,
        progressProvider = animateProgressProvider,
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxSize()
                    .clip(CapsuleDefaults.Shape)
                    .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier =
                    Modifier
                        .graphicsLayer {
                            scaleX = closeScale
                            scaleY = closeScale
                        }
                        .size(40.dp)
                        .clip(CircleShape)
                        .clickable(interactionSource = closeInteractionSource, indication = null) { onCloseClick() },
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_collapse),
                    contentDescription = stringResource(R.string.collapse),
                    modifier = Modifier.size(20.dp),
                )
            }

            Row(
                modifier =
                    Modifier
                        .weight(1f)
                        .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val albumArtModifier =
                    Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))

                if (state.coverUrl.isNotEmpty()) {
                    AsyncImage(
                        model = state.coverUrl,
                        contentDescription = null,
                        modifier = albumArtModifier,
                        contentScale = ContentScale.Crop,
                    )
                } else {
                    Image(
                        painter = painterResource(id = state.placeholderResId),
                        contentDescription = null,
                        modifier = albumArtModifier,
                        contentScale = ContentScale.Crop,
                    )
                }

                Column(
                    modifier =
                        Modifier
                            .padding(start = 12.dp)
                            .weight(1f),
                    verticalArrangement = Arrangement.Center,
                ) {
                    MarqueeText(
                        text = state.title,
                        style =
                            TextStyle(
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                shadow = SoftTextShadow,
                            ),
                        maxLines = 1,
                        modifier = Modifier,
                        isVisible = isVisible,
                    )

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MarqueeText(
                            text = state.artist,
                            style =
                                TextStyle(
                                    color = Color(0xD9FFFFFF),
                                    fontSize = 12.sp,
                                    shadow = SoftTextShadow,
                                ),
                            maxLines = 1,
                            modifier = Modifier.weight(1f, fill = false),
                            isVisible = isVisible,
                        )
                        if (isLyricsCachedOffline) {
                            Spacer(Modifier.width(6.dp))
                            Icon(
                                imageVector = Icons.Rounded.CloudDone,
                                contentDescription = "Saved offline",
                                tint = Color(0xFF9DF0B0),
                                modifier = Modifier.size(13.dp),
                            )
                        }
                    }
                }
            }

            Box(
                modifier =
                    Modifier
                        .graphicsLayer {
                            scaleX = moreScale
                            scaleY = moreScale
                        }
                        .size(40.dp)
                        .clip(CircleShape)
                        .clickable(interactionSource = moreInteractionSource, indication = null) { onMoreClick() },
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_more),
                    contentDescription = stringResource(R.string.more_label),
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}
