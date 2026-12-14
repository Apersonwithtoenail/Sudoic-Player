/*
 * Sudoic (2026) | Original work by MuwMix
 * https://github.com/MuwMx/Sudoic
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.ui.player.player_0

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.composed
import dev.chrisbanes.haze.ExperimentalHazeApi
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazePerformanceMode
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import moe.rukamori.archivetune.constants.BlurNavBarKey
import moe.rukamori.archivetune.ui.settings.SettingsDimensions
import moe.rukamori.archivetune.ui.theme.LocalAppBackdrop
import moe.rukamori.archivetune.ui.theme.LocalLiquidGlassConfig
import moe.rukamori.archivetune.utils.rememberPreference

@Composable
internal fun rememberMiniHazeStyle(
    pureBlack: Boolean,
    blurRadius: Float,
    gradientColor: Int = 0,
): HazeBlurStyle {
    val defaultContainer = MaterialTheme.colorScheme.surfaceContainer
    val liquidGlass = LocalLiquidGlassConfig.current
    val tintColor = remember(pureBlack, gradientColor, defaultContainer) {
        if (pureBlack) Color.Black
        else if (gradientColor != 0) Color(gradientColor)
        else defaultContainer
    }
    val baseTintAlpha = if (pureBlack) SettingsDimensions.HazePureBlackTintAlpha else SettingsDimensions.HazeDefaultTintAlpha
    val fixedTintAlpha =
        if (liquidGlass.enabled) {
            val k = liquidGlass.clampedIntensity
            (baseTintAlpha * (0.90f - 0.22f * k)).coerceIn(0.30f, baseTintAlpha)
        } else {
            baseTintAlpha
        }

    return remember(tintColor, blurRadius, pureBlack, defaultContainer, fixedTintAlpha) {
        val tintEffect = HazeColorEffect.tint(tintColor.copy(alpha = fixedTintAlpha))
        HazeBlurStyle {
            backgroundColor(if (pureBlack) Color.Black else defaultContainer)
            colorEffects(listOf(tintEffect))
            fallbackColorEffect(tintEffect)
            blurRadius(blurRadius.dp)
            noiseFactor(SettingsDimensions.HazeNoiseFactor)
        }
    }
}

@Composable
internal fun rememberBackgroundGradient(gradientColor: Int): Brush {
    val defaultContainer = MaterialTheme.colorScheme.surfaceContainer
    val color = remember(gradientColor, defaultContainer) {
        if (gradientColor != 0) Color(gradientColor) else defaultContainer
    }

    return remember(color) {
        Brush.verticalGradient(
            colors = listOf(color, color)
        )
    }
}

@OptIn(ExperimentalHazeApi::class)
internal fun Modifier.playerSheetBackdrop(
    hazeState: HazeState?,
    hazeStyle: HazeBlurStyle,
    backgroundBrush: Brush,
    pureBlack: Boolean = false,
    blurNavBar: Boolean? = null,
    expansionFractionProvider: () -> Float = { 0f },
): Modifier = this.composed {
    val (blurNavBarPref) = rememberPreference(BlurNavBarKey, defaultValue = true)
    val effectiveBlurNavBar = blurNavBar ?: blurNavBarPref
    val liquidGlass = LocalLiquidGlassConfig.current
    val hasRefractiveMiniGlass = liquidGlass.enabled && LocalAppBackdrop.current != null

    val currentProvider by rememberUpdatedState(expansionFractionProvider)
    val isMiniRefractiveActive by remember(hasRefractiveMiniGlass) {
        derivedStateOf { hasRefractiveMiniGlass && currentProvider() < 0.25f }
    }

    if (isMiniRefractiveActive) {
        // PlayerSheetScaffold draws InterTune's kyant.backdrop refractive Liquid Glass directly
        // at the exact mini-player capsule bounds; leave the inner layer transparent so the lens refracts cleanly.
        return@composed Modifier
    }

    val baseBackground = if (pureBlack) {
        Modifier.background(Color.Black)
    } else {
        Modifier.background(backgroundBrush)
    }

    if (hazeState != null && !pureBlack && effectiveBlurNavBar) {
        val isBlurEnabled by remember {
            derivedStateOf { currentProvider() < 0.99f }
        }
        val dynamicStyle = remember(hazeStyle, isBlurEnabled) {
            hazeStyle.then {
                blurEnabled(isBlurEnabled)
            }
        }
        baseBackground.then(
            Modifier.hazeBlur(
                input = HazeInput.Sources(hazeState),
                style = dynamicStyle,
                performanceMode = HazePerformanceMode.Fixed(SettingsDimensions.HazeQualityFraction),
            ),
        )
    } else {
        baseBackground
    }
}

internal fun Modifier.playerSheetGlassBorder(
    expansionFractionProvider: () -> Float,
    density: Density,
): Modifier = this.composed {
    val liquidGlass = LocalLiquidGlassConfig.current
    val hasRefractiveBackdrop = liquidGlass.enabled && LocalAppBackdrop.current != null
    val primaryTint = MaterialTheme.colorScheme.primary

    if (hasRefractiveBackdrop) {
        // kyant.backdrop's lens(depthEffect = true) renders its own realistic 3D glass rim.
        return@composed Modifier
    }

    Modifier.drawWithCache {
        val isLiquid = liquidGlass.enabled
        val k = liquidGlass.clampedIntensity
        val strokeWidthPx =
            if (isLiquid) {
                1.1.dp.toPx()
            } else {
                SettingsDimensions.GlassBorderThickness.toPx()
            }
        val halfStroke = strokeWidthPx / 2f
        val borderBrush =
            if (isLiquid) {
                Brush.linearGradient(
                    colorStops = arrayOf(
                        0.0f to Color.White.copy(alpha = (0.48f * k).coerceIn(0f, 0.58f)),
                        0.36f to primaryTint.copy(alpha = (0.22f * k).coerceIn(0f, 0.30f)),
                        0.72f to Color.White.copy(alpha = (0.08f * k).coerceIn(0f, 0.16f)),
                        1.0f to Color.White.copy(alpha = (0.26f * k).coerceIn(0f, 0.36f)),
                    ),
                    start = Offset.Zero,
                    end = Offset(size.width, size.height),
                )
            } else {
                Brush.verticalGradient(
                    0.0f to Color.White.copy(alpha = SettingsDimensions.GlassBorderTopAlpha),
                    1.0f to Color.Black.copy(alpha = SettingsDimensions.GlassBorderBottomAlpha)
                )
            }
        val innerSheenBrush =
            if (isLiquid) {
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to Color.White.copy(alpha = 0.18f * k),
                        0.34f to Color.White.copy(alpha = 0.03f * k),
                        0.70f to Color.Transparent,
                        1.0f to primaryTint.copy(alpha = 0.08f * k),
                    ),
                    startY = 0f,
                    endY = size.height,
                )
            } else {
                null
            }

        onDrawWithContent {
            val fraction = expansionFractionProvider()
            drawContent()

            if (fraction < SettingsDimensions.FullyExpandedThreshold) {
                val borderFade = (1f - (fraction / SettingsDimensions.ExpansionThresholdFraction)).coerceIn(0f, 1f)
                if (borderFade > 0f) {
                    val radiusPx = with(density) {
                        androidx.compose.ui.unit.lerp(32.dp, 0.dp, fraction.coerceIn(0f, 1f)).toPx()
                    }
                    if (innerSheenBrush != null) {
                        drawRoundRect(
                            brush = innerSheenBrush,
                            alpha = borderFade,
                            topLeft = Offset.Zero,
                            size = size,
                            cornerRadius = CornerRadius(radiusPx, radiusPx),
                        )
                    }
                    if (strokeWidthPx > 0f) {
                        drawRoundRect(
                            brush = borderBrush,
                            alpha = borderFade,
                            topLeft = Offset(halfStroke, halfStroke),
                            size = Size(
                                (size.width - strokeWidthPx).coerceAtLeast(0f),
                                (size.height - strokeWidthPx).coerceAtLeast(0f),
                            ),
                            cornerRadius = CornerRadius(radiusPx, radiusPx),
                            style = Stroke(width = strokeWidthPx)
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun rememberPlayerSheetPillShape(
    density: Density,
    expansionFraction: Animatable<Float, *>,
    isDocked: Boolean = true,
): Shape = remember(density, isDocked) {
    object : Shape {
        override fun createOutline(
            size: Size,
            layoutDirection: LayoutDirection,
            density: Density
        ): Outline {
            if (size.width <= 0f || size.height <= 0f) return Outline.Rectangle(Rect.Zero)
            val fraction = expansionFraction.value
            if (fraction >= 0.99f) return Outline.Rectangle(Rect(0f, 0f, size.width, size.height))
            val topRadiusPx = with(density) {
                androidx.compose.ui.unit.lerp(32.dp, 0.dp, fraction.coerceIn(0f, 1f)).toPx()
            }
            val bottomCornerDp = if (isDocked) 10.dp else 28.dp
            val bottomRadiusPx = with(density) {
                androidx.compose.ui.unit.lerp(bottomCornerDp, 0.dp, fraction.coerceIn(0f, 1f)).toPx()
            }
            val topCorner = CornerRadius(topRadiusPx, topRadiusPx)
            val bottomCorner = CornerRadius(bottomRadiusPx, bottomRadiusPx)
            return Outline.Rounded(
                RoundRect(
                    left = 0f,
                    top = 0f,
                    right = size.width,
                    bottom = size.height,
                    topLeftCornerRadius = topCorner,
                    topRightCornerRadius = topCorner,
                    bottomRightCornerRadius = bottomCorner,
                    bottomLeftCornerRadius = bottomCorner
                )
            )
        }
    }
}
