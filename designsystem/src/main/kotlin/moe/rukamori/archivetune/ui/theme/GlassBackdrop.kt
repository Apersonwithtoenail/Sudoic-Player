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
import androidx.compose.ui.draw.clip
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
 * The app content stack, published as a backdrop for glass panels (dock, mini-player, top bar pills)
 * to refract via Android 13+ AGSL RuntimeShader lens refraction (InterTune's kyant.backdrop engine).
 *
 * A layer must NEVER contain one of its own readers.
 */
val LocalAppBackdrop = staticCompositionLocalOf<LayerBackdrop?> { null }

/**
 * The full player's Living Blur / artwork backdrop, published for full-player connected action pills
 * and capsules to blur & refract live artwork behind them.
 */
val LocalPlayerBackdrop = staticCompositionLocalOf<LayerBackdrop?> { null }

fun supportsRefractiveLiquidGlass(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

/**
 * InterTune's connected pill group corner geometry:
 * outer ends are full pills (20dp), joined inner seams are soft 6dp corners.
 */
fun interTuneConnectedShape(
    first: Boolean,
    last: Boolean,
    outerRadius: Dp = 20.dp,
    innerRadius: Dp = 6.dp,
): RoundedCornerShape = RoundedCornerShape(
    topStart = if (first) outerRadius else innerRadius,
    bottomStart = if (first) outerRadius else innerRadius,
    topEnd = if (last) outerRadius else innerRadius,
    bottomEnd = if (last) outerRadius else innerRadius,
)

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
    val blur: Dp get() = lerp(6.dp, 32.dp, frost)
    val lensT: Float get() = refraction.coerceIn(0.15f, 1f)

    fun tintAlpha(min: Float = 0.52f, max: Float = 0.97f): Float = lerp(min, max, frost)

    @Composable
    fun tint(
        elevation: Dp = 6.dp,
        min: Float = 0.52f,
        max: Float = 0.97f,
    ): Color = MaterialTheme.colorScheme.surfaceColorAtElevation(elevation).copy(alpha = tintAlpha(min, max))

    @Composable
    fun buttonTint(): Color {
        val floor = if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) 0.75f else 0.55f
        return MaterialTheme.colorScheme.primaryContainer.copy(alpha = tintAlpha(min = floor, max = 0.95f))
    }

    @Composable
    fun stillFill(elevation: Dp = 6.dp): Color =
        MaterialTheme.colorScheme.surfaceColorAtElevation(elevation).copy(alpha = 0.98f)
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
 * InterTune's authentic AGSL GPU refractive Liquid Glass panel modifier:
 * vibrancy + frosted blur + chromatic lens edge refraction + translucent tint.
 *
 * Intentionally omits any manual white stroke border — kyant.backdrop's lens(depthEffect = true)
 * renders its own optical highlight and shadow rim natively, exactly matching InterTune.
 */
@Composable
fun Modifier.interTuneLiquidGlass(
    glass: GlassSpec,
    shape: Shape,
    tint: Color = glass.tint(min = 0.52f, max = 0.96f),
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
}

/**
 * InterTune's frosted action-segment glass (Player.kt PlayerActionSegment):
 * vibrancy + blur WITHOUT bright lens rim highlights/shadows, so compact 40dp connected
 * player buttons read as sleek silky frosted pills rather than noisy outlined bubbles.
 */
@Composable
fun Modifier.interTuneFrostedSegment(
    glass: GlassSpec?,
    shape: Shape,
    containerColor: Color,
    filled: Boolean,
    idleTintColor: Color = Color.White,
): Modifier {
    val safeShape = if (shape is CornerBasedShape) shape else RoundedCornerShape(20.dp)
    if (glass == null) {
        return this
            .clip(safeShape)
            .background(if (filled) containerColor else idleTintColor.copy(alpha = 0.14f), safeShape)
    }
    val currentShape = rememberUpdatedState(safeShape)
    val shapeProvider = remember { { currentShape.value } }
    val fillColor =
        if (filled) {
            containerColor.copy(alpha = lerp(0.95f, 0.82f, glass.refraction))
        } else {
            idleTintColor.copy(alpha = 0.16f)
        }
    return this
        .clip(safeShape)
        .then(
            if (glass.still) {
                Modifier
            } else {
                Modifier.drawBackdrop(
                    backdrop = glass.backdrop,
                    shape = shapeProvider,
                    effects = {
                        vibrancy()
                        blur(lerp(16f, 6f, glass.refraction).dp.toPx())
                    },
                    highlight = { null },
                    shadow = { null },
                )
            },
        )
        .background(fillColor, safeShape)
}
