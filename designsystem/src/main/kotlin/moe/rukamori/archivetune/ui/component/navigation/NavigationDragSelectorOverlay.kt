package moe.rukamori.archivetune.ui.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import moe.rukamori.archivetune.constants.NavigationTabSelectorAlpha
import moe.rukamori.archivetune.constants.NavigationTabSlotPaddingVertical
import moe.rukamori.archivetune.ui.theme.LocalLiquidGlassConfig

@Composable
internal fun NavigationDragSelectorOverlay(
    selectorState: NavigationTabSelectorState,
    modifier: Modifier = Modifier,
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val selectorColor = primaryColor.copy(alpha = NavigationTabSelectorAlpha)
    val liquidGlass = LocalLiquidGlassConfig.current
    val density = LocalDensity.current
    val verticalPaddingPx = with(density) { NavigationTabSlotPaddingVertical.toPx() }
    val rimStrokePx = with(density) { 0.85.dp.toPx() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .drawWithContent {
                if (selectorState.tabWidthPx > 0f && selectorState.selectorWidthAnimatable.value > 0f) {
                    val currentWidth = selectorState.selectorWidthAnimatable.value
                    val currentX = selectorState.selectorXAnimatable.value
                    val height = size.height - (verticalPaddingPx * 2)
                    val top = verticalPaddingPx
                    val left = currentX - currentWidth / 2f
                    val cornerRadius = CornerRadius(height / 2f, height / 2f)

                    if (liquidGlass.enabled) {
                        val k = liquidGlass.clampedIntensity
                        val pillBrush = Brush.verticalGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.24f * k),
                                primaryColor.copy(alpha = (NavigationTabSelectorAlpha + 0.06f * k).coerceAtMost(0.32f)),
                                primaryColor.copy(alpha = (NavigationTabSelectorAlpha * 0.75f).coerceAtMost(0.24f)),
                            ),
                            startY = top,
                            endY = top + height,
                        )
                        val rimBrush = Brush.linearGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.42f * k),
                                primaryColor.copy(alpha = 0.22f * k),
                                Color.White.copy(alpha = 0.18f * k),
                            ),
                            start = Offset(left, top),
                            end = Offset(left + currentWidth, top + height),
                        )
                        drawRoundRect(
                            brush = pillBrush,
                            topLeft = Offset(left, top),
                            size = Size(currentWidth, height),
                            cornerRadius = cornerRadius,
                        )
                        drawRoundRect(
                            brush = rimBrush,
                            topLeft = Offset(left + rimStrokePx / 2f, top + rimStrokePx / 2f),
                            size = Size(
                                (currentWidth - rimStrokePx).coerceAtLeast(0f),
                                (height - rimStrokePx).coerceAtLeast(0f),
                            ),
                            cornerRadius = cornerRadius,
                            style = Stroke(width = rimStrokePx),
                        )
                    } else {
                        drawRoundRect(
                            color = selectorColor,
                            topLeft = Offset(left, top),
                            size = Size(currentWidth, height),
                            cornerRadius = cornerRadius,
                        )
                    }
                }
            },
    )
}

@Composable
internal fun NavigationDragSelectorOverlay(
    dragState: NavigationBarGestureState,
    modifier: Modifier = Modifier,
) {
    NavigationDragSelectorOverlay(
        selectorState = dragState.selectorState,
        modifier = modifier,
    )
}
