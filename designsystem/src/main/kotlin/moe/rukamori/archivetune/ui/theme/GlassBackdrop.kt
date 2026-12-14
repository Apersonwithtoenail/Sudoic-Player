/*
 * Sudoic (2026) | Ported from InterTune (Copyright (C) 2026 InterTune)
 * SPDX-License-Identifier: GPL-3.0
 */

package moe.rukamori.archivetune.ui.theme

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.surfaceColorAtElevation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.util.lerp
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.emptyBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import kotlin.math.sqrt

/**
 * The app content stack, published as a backdrop for glass panels (dock, mini-player) to refract
 * via Android 13+ AGSL RuntimeShader lens refraction (InterTune's kyant.backdrop engine).
 *
 * A layer must NEVER contain one of its own readers.
 */
val LocalAppBackdrop = staticCompositionLocalOf<LayerBackdrop?> { null }

/**
 * The full player's artwork/blur backdrop, published for full-player capsules, buttons, and pills
 * to refract live album art behind them.
 */
val LocalPlayerBackdrop = staticCompositionLocalOf<LayerBackdrop?> { null }

fun supportsRefractiveLiquidGlass(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

/**
 * Resolved InterTune glass parameters derived from the single intensity slider (0..1):
 * - Higher intensity = MORE glassy (stronger lens refraction, clearer/less opaque tint).
 * - [frost] falls gently as intensity rises so text stays readable even at 100%.
 */
@Immutable
data class GlassSpec(
    val backdrop: LayerBackdrop,
    val intensity: Float,
    val still: Boolean = false,
) {
    val refraction: Float get() = intensity.coerceIn(0f, 1f)
    val frost: Float get() = 1f - sqrt(intensity.coerceIn(0f, 1f))
    val blur: Dp get() = lerp(6.dp, 28.dp, frost)
    val lensT: Float get() = refraction.coerceIn(0.18f, 1f)

    fun tintAlpha(min: Float = 0.48f, max: Float = 0.94f): Float = lerp(min, max, frost)

    @Composable
    fun tint(
        elevation: Dp = 6.dp,
        min: Float = 0.48f,
        max: Float = 0.94f,
    ): Color = MaterialTheme.colorScheme.surfaceColorAtElevation(elevation).copy(alpha = tintAlpha(min, max))

    @Composable
    fun buttonTint(): Color {
        val floor = if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) 0.68f else 0.48f
        return MaterialTheme.colorScheme.primaryContainer.copy(alpha = tintAlpha(min = floor, max = 0.92f))
    }

    @Composable
    fun stillFill(elevation: Dp = 6.dp): Color =
        MaterialTheme.colorScheme.surfaceColorAtElevation(elevation).copy(alpha = 0.96f)
}

@Composable
fun rememberAppGlassSpec(): GlassSpec? {
    val config = LocalLiquidGlassConfig.current
    if (!config.enabled) return null
    val backdrop = LocalAppBackdrop.current ?: return null
    return remember(backdrop, config.intensity) {
        GlassSpec(
            backdrop = backdrop,
            intensity = config.clampedIntensity,
        )
    }
}

@Composable
fun rememberPlayerGlassSpec(): GlassSpec? {
    val config = LocalLiquidGlassConfig.current
    if (!config.enabled) return null
    val backdrop = LocalPlayerBackdrop.current ?: return null
    return remember(backdrop, config.intensity) {
        GlassSpec(
            backdrop = backdrop,
            intensity = config.clampedIntensity,
        )
    }
}

fun Modifier.stillGlass(shape: () -> Shape): Modifier =
    drawBackdrop(backdrop = emptyBackdrop(), shape = shape, effects = {})

/**
 * InterTune's real AGSL GPU refractive Liquid Glass panel modifier:
 * vibrancy + frosted blur + chromatic lens edge refraction + translucent tint.
 */
@Composable
fun Modifier.interTuneLiquidGlass(
    glass: GlassSpec,
    shape: Shape,
    tint: Color = glass.tint(min = 0.54f, max = 0.94f),
    refractionHeight: Dp = 12.dp,
    refractionAmount: Dp = 24.dp,
    chromaticAberration: Boolean = true,
): Modifier {
    val safeShape = if (shape is CornerBasedShape) shape else RoundedCornerShape(28.dp)
    val currentShape = rememberUpdatedState(safeShape)
    val shapeProvider = remember { { currentShape.value } }
    if (glass.still) {
        return this
            .stillGlass(shapeProvider)
            .background(glass.stillFill(), safeShape)
            .background(tint, safeShape)
    }
    return this
        .drawBackdrop(
            backdrop = glass.backdrop,
            shape = shapeProvider,
            effects = {
                vibrancy()
                blur(glass.blur.toPx())
                lens(
                    refractionHeight = refractionHeight.toPx() * glass.lensT,
                    refractionAmount = refractionAmount.toPx() * glass.lensT,
                    depthEffect = true,
                    chromaticAberration = chromaticAberration,
                )
            },
        )
        .background(tint, safeShape)
        .liquidGlassBorder(
            shape = safeShape,
            strokeWidth = 0.8.dp,
            intensity = (0.45f + 0.55f * glass.refraction).coerceIn(0.35f, 1f),
            tintColor = Color.White,
        )
}
