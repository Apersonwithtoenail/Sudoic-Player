/*
 * Sudoic (2026) | Audio-Reactive Living Blur Backdrop for Synced Lyrics
 * SPDX-License-Identifier: GPL-3.0
 */

package moe.rukamori.archivetune.ui.player.lyrics_0

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.transformations
import moe.rukamori.archivetune.constants.LivingBlurColoursKey
import moe.rukamori.archivetune.constants.LivingBlurEnabledKey
import moe.rukamori.archivetune.ui.player.player_0.living.LivingBackground
import moe.rukamori.archivetune.ui.player.player_0.living.LivingColours
import moe.rukamori.archivetune.ui.state.PlayerUiState
import moe.rukamori.archivetune.utils.FastBlurTransformation
import moe.rukamori.archivetune.utils.rememberPreference

@Composable
fun LyricsBackgroundLayers(
    state: PlayerUiState,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val (livingBlurEnabled) = rememberPreference(LivingBlurEnabledKey, defaultValue = true)
    val (livingBlurColoursName) = rememberPreference(LivingBlurColoursKey, defaultValue = LivingColours.COVER.name)
    val livingColours =
        remember(livingBlurColoursName) {
            runCatching { LivingColours.valueOf(livingBlurColoursName) }.getOrDefault(LivingColours.COVER)
        }

    val targetCoverUrl = state.coverUrl.trim().takeIf { it.isNotBlank() }

    val blurImageRequest =
        remember(targetCoverUrl) {
            ImageRequest
                .Builder(context)
                .data(targetCoverUrl)
                .size(96)
                .transformations(FastBlurTransformation(radius = 25, sampling = 1f))
                .build()
        }

    Box(modifier = modifier.fillMaxSize()) {
        if (livingBlurEnabled && targetCoverUrl != null) {
            LivingBackground(
                cover = targetCoverUrl,
                playing = state.isPlaying,
                onScreen = state.isLyricsVisible,
                covered = false,
                strength = 0.55f,
                smoothing = 0.55f,
                colours = livingColours,
                alpha = 1f,
                modifier = Modifier.fillMaxSize(),
            )
            // Subtle readability scrim so glowing white synced lyrics pop over bright covers
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors =
                                    listOf(
                                        Color.Black.copy(alpha = 0.42f),
                                        Color.Black.copy(alpha = 0.30f),
                                        Color.Black.copy(alpha = 0.48f),
                                    ),
                            ),
                        ),
            )
        } else if (state.isBlurBackgroundEnabled) {
            if (targetCoverUrl != null) {
                AsyncImage(
                    model = blurImageRequest,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.45f)),
            )
        } else {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors =
                                    listOf(
                                        Color(state.darkMutedColor),
                                        Color(0xFF121212),
                                    ),
                            ),
                        ),
            )
        }
    }
}
