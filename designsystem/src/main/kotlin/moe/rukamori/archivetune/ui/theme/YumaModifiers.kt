/*
 * Sudoic (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.material3.MaterialTheme
import moe.rukamori.archivetune.ui.haptics.LocalYumaHaptics
import moe.rukamori.archivetune.ui.settings.SettingsAnimations
import moe.rukamori.archivetune.ui.settings.SettingsDimensions

enum class YumaSegmentPosition { Single, First, Middle, Last }

fun yumaSegmentPosition(index: Int, count: Int): YumaSegmentPosition = when {
    count <= 1 -> YumaSegmentPosition.Single
    index == 0 -> YumaSegmentPosition.First
    index == count - 1 -> YumaSegmentPosition.Last
    else -> YumaSegmentPosition.Middle
}

fun yumaSegmentAlphas(position: YumaSegmentPosition): Pair<Float, Float> = when (position) {
    YumaSegmentPosition.Single -> 0.20f to 0.04f
    YumaSegmentPosition.First -> 0.20f to 0.08f
    YumaSegmentPosition.Middle -> 0.08f to 0.08f
    YumaSegmentPosition.Last -> 0.08f to 0.04f
}

@Immutable
data class PseudoBlur(
    val backgroundColor: Color,
    val borderColor: Color = Color.White,
    val shadowColor: Color = Color.Black,
    val strokeWidth: Dp = SettingsDimensions.GlassBorderThickness,
    val topAlpha: Float = 0.20f,
    val bottomAlpha: Float = 0.08f,
) {
    companion object {
        @Composable
        fun default(
            position: YumaSegmentPosition = YumaSegmentPosition.Single,
            backgroundColor: Color = LocalYumaColors.current.glassBackground,
            borderColor: Color = LocalYumaColors.current.glassBorder,
            shadowColor: Color = Color.Black,
            strokeWidth: Dp = SettingsDimensions.GlassBorderThickness,
            topAlpha: Float? = null,
            bottomAlpha: Float? = null,
        ): PseudoBlur {
            val defaultAlphas = yumaSegmentAlphas(position)
            return PseudoBlur(
                backgroundColor = backgroundColor,
                borderColor = borderColor,
                shadowColor = shadowColor,
                strokeWidth = strokeWidth,
                topAlpha = topAlpha ?: defaultAlphas.first,
                bottomAlpha = bottomAlpha ?: defaultAlphas.second,
            )
        }
    }
}

// Two-pass glassStroke intent: top highlight + bottom chamfer in one vertical gradient, no clipRect overdraw on 120fps.
fun Modifier.glassStroke(
    shape: Shape,
    strokeWidth: Dp = SettingsDimensions.GlassBorderThickness,
    topAlpha: Float = 0.20f,
    bottomAlpha: Float = 0.08f,
    topColor: Color = Color.White,
    bottomColor: Color = Color.Black
): Modifier = this.border(
    width = strokeWidth,
    brush = Brush.verticalGradient(
        0.0f to topColor.copy(alpha = topAlpha),
        1.0f to bottomColor.copy(alpha = bottomAlpha)
    ),
    shape = shape
)

fun Modifier.glassBorder(
    shape: Shape,
    strokeWidth: Dp = SettingsDimensions.GlassBorderThickness,
    topAlpha: Float = 0.20f,
    bottomAlpha: Float = 0.08f,
    baseColor: Color = Color.White
): Modifier = glassStroke(
    shape = shape,
    strokeWidth = strokeWidth,
    topAlpha = topAlpha,
    bottomAlpha = bottomAlpha,
    topColor = baseColor,
    bottomColor = Color.Black
)

fun Modifier.liquidGlassBorder(
    shape: Shape,
    strokeWidth: Dp = 1.dp,
    intensity: Float = 0.75f,
    tintColor: Color = Color.White,
): Modifier {
    val k = intensity.coerceIn(0.25f, 1f)
    return this.border(
        width = strokeWidth,
        brush = Brush.linearGradient(
            colorStops = arrayOf(
                0.0f to Color.White.copy(alpha = (0.44f * k).coerceIn(0f, 0.55f)),
                0.35f to tintColor.copy(alpha = (0.20f * k).coerceIn(0f, 0.30f)),
                0.70f to Color.White.copy(alpha = (0.06f * k).coerceIn(0f, 0.14f)),
                1.0f to Color.White.copy(alpha = (0.24f * k).coerceIn(0f, 0.34f)),
            ),
            start = Offset.Zero,
            end = Offset.Infinite,
        ),
        shape = shape,
    )
}

@Composable
fun Modifier.liquidGlassOverlay(
    shape: Shape = RoundedCornerShape(SettingsDimensions.GlassCornerRadius),
    strokeWidth: Dp = 1.dp,
    tintColor: Color = MaterialTheme.colorScheme.primary,
    intensityOverride: Float? = null,
): Modifier {
    val config = LocalLiquidGlassConfig.current
    if (!config.enabled && intensityOverride == null) return this
    val k = (intensityOverride ?: config.clampedIntensity).coerceIn(0.25f, 1f)
    val sheenBrush = remember(k, tintColor) {
        Brush.verticalGradient(
            colorStops = arrayOf(
                0.0f to Color.White.copy(alpha = 0.18f * k),
                0.28f to Color.White.copy(alpha = 0.05f * k),
                0.58f to Color.Transparent,
                1.0f to tintColor.copy(alpha = 0.09f * k),
            ),
        )
    }
    return this
        .background(sheenBrush, shape)
        .liquidGlassBorder(
            shape = shape,
            strokeWidth = strokeWidth,
            intensity = k,
            tintColor = tintColor,
        )
}

@Composable
fun Modifier.liquidGlass(
    shape: Shape = RoundedCornerShape(SettingsDimensions.GlassCornerRadius),
    containerColor: Color = LocalYumaColors.current.glassBackground,
    tintColor: Color = MaterialTheme.colorScheme.primary,
    strokeWidth: Dp = 1.dp,
    intensityOverride: Float? = null,
): Modifier {
    val config = LocalLiquidGlassConfig.current
    if (!config.enabled && intensityOverride == null) {
        return this
            .clip(shape)
            .background(containerColor, shape)
    }
    return this
        .clip(shape)
        .background(containerColor, shape)
        .liquidGlassOverlay(
            shape = shape,
            strokeWidth = strokeWidth,
            tintColor = tintColor,
            intensityOverride = intensityOverride,
        )
}

@Composable
fun Modifier.pseudoGlass(
    shape: Shape = RoundedCornerShape(SettingsDimensions.GlassCornerRadius),
    pseudoBlur: PseudoBlur = PseudoBlur.default(),
): Modifier {
    val liquidConfig = LocalLiquidGlassConfig.current
    if (liquidConfig.enabled) {
        val k = liquidConfig.clampedIntensity
        val primaryTint = MaterialTheme.colorScheme.primary
        val sheenBrush = remember(k, primaryTint) {
            Brush.verticalGradient(
                colorStops = arrayOf(
                    0.0f to Color.White.copy(alpha = 0.14f * k),
                    0.32f to Color.White.copy(alpha = 0.03f * k),
                    0.65f to Color.Transparent,
                    1.0f to primaryTint.copy(alpha = 0.06f * k),
                ),
            )
        }
        val effectiveStroke = if (pseudoBlur.strokeWidth > 0.dp) pseudoBlur.strokeWidth else 0.7.dp
        return this
            .clip(shape)
            .background(pseudoBlur.backgroundColor, shape)
            .background(sheenBrush, shape)
            .liquidGlassBorder(
                shape = shape,
                strokeWidth = effectiveStroke,
                intensity = k * 0.45f,
                tintColor = primaryTint,
            )
    }

    val specularBrush = remember {
        Brush.verticalGradient(
            0.0f to Color.White.copy(alpha = 0.06f),
            0.4f to Color.Transparent,
            1.0f to Color.Black.copy(alpha = 0.04f)
        )
    }

    return this
        .clip(shape)
        .background(pseudoBlur.backgroundColor, shape)
        .background(specularBrush, shape)
        .glassStroke(
            shape = shape,
            strokeWidth = pseudoBlur.strokeWidth,
            topAlpha = pseudoBlur.topAlpha,
            bottomAlpha = pseudoBlur.bottomAlpha,
            topColor = pseudoBlur.borderColor,
            bottomColor = pseudoBlur.shadowColor
        )
}

@Composable
fun Modifier.pseudoGlass(
    shape: Shape = RoundedCornerShape(SettingsDimensions.GlassCornerRadius),
    position: YumaSegmentPosition = YumaSegmentPosition.Single,
    backgroundColor: Color = LocalYumaColors.current.glassBackground,
    borderColor: Color = LocalYumaColors.current.glassBorder,
    strokeWidth: Dp = SettingsDimensions.GlassBorderThickness,
    topAlpha: Float? = null,
    bottomAlpha: Float? = null,
): Modifier = pseudoGlass(
    shape = shape,
    pseudoBlur = PseudoBlur.default(
        position = position,
        backgroundColor = backgroundColor,
        borderColor = borderColor,
        strokeWidth = strokeWidth,
        topAlpha = topAlpha,
        bottomAlpha = bottomAlpha,
    )
)

@Composable
fun Modifier.yumaGlassCard(
    shape: Shape = RoundedCornerShape(SettingsDimensions.GlassCornerRadius),
    backgroundColor: Color = LocalYumaColors.current.glassBackground,
    borderColor: Color = LocalYumaColors.current.glassBorder,
    strokeWidth: Dp = SettingsDimensions.GlassBorderThickness,
    position: YumaSegmentPosition = YumaSegmentPosition.Single,
    topAlpha: Float? = null,
    bottomAlpha: Float? = null,
): Modifier = pseudoGlass(
    shape = shape,
    position = position,
    backgroundColor = backgroundColor,
    borderColor = borderColor,
    strokeWidth = strokeWidth,
    topAlpha = topAlpha,
    bottomAlpha = bottomAlpha,
)
@Composable
fun Modifier.yumaClickable(
    enabled: Boolean = true,
    pressedScale: Float = SettingsAnimations.PressScale,
    onClick: () -> Unit
): Modifier {
    val interactionSource = remember { MutableInteractionSource() }
    val disableAnimations = LocalDisableAnimations.current

    if (disableAnimations || !enabled) {
        return this.clickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled,
            onClick = onClick
        )
    }

    val isPressedState = interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressedState.value) pressedScale else 1f,
        animationSpec = if (isPressedState.value) {
            tween(durationMillis = 60, easing = CubicBezierEasing(0.25f, 0.1f, 0.25f, 1.0f))
        } else {
            SettingsAnimations.pressSpring()
        },
        label = "yumaClickScale",
    )

    return this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = true,
            onClick = onClick
        )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.yumaCombinedClickable(
    enabled: Boolean = true,
    pressedScale: Float = SettingsAnimations.PressScale,
    onLongClick: (() -> Unit)? = null,
    onDoubleClick: (() -> Unit)? = null,
    onClick: () -> Unit
): Modifier {
    val interactionSource = remember { MutableInteractionSource() }
    val disableAnimations = LocalDisableAnimations.current
    val haptics = LocalYumaHaptics.current

    val hapticOnClick = remember(onClick, haptics) {
        {
            haptics.click()
            onClick()
        }
    }

    val hapticOnLongClick = remember(onLongClick, haptics) {
        onLongClick?.let {
            {
                haptics.longPress()
                it()
            }
        }
    }

    if (disableAnimations || !enabled) {
        return this.combinedClickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled,
            onLongClick = if (onLongClick != null) hapticOnLongClick else null,
            onDoubleClick = onDoubleClick,
            onClick = hapticOnClick
        )
    }

    val isPressedState = interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressedState.value) pressedScale else 1f,
        animationSpec = if (isPressedState.value) {
            tween(durationMillis = 60, easing = CubicBezierEasing(0.25f, 0.1f, 0.25f, 1.0f))
        } else {
            SettingsAnimations.pressSpring()
        },
        label = "yumaCombinedClickScale",
    )

    return this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .combinedClickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled,
            onLongClick = if (onLongClick != null) hapticOnLongClick else null,
            onDoubleClick = onDoubleClick,
            onClick = hapticOnClick
        )
}
