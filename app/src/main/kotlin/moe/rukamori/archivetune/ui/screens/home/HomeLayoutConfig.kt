package moe.rukamori.archivetune.ui.screens.home

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp

object HomeLayoutConfig {
    val shelfSpacing: Dp = 12.dp
    val shelfHorizontalPadding: Dp = 16.dp

    fun cardWidth(availableWidth: Dp): Dp {
        val usableWidth = availableWidth - (shelfHorizontalPadding * 2)
        return (usableWidth / 2.02f).coerceIn(156.dp, 188.dp)
    }

    fun artistSize(availableWidth: Dp): Dp =
        (cardWidth(availableWidth) * 0.88f).coerceIn(136.dp, 168.dp)

    fun quickPicksHeroHeight(availableWidth: Dp): Dp = when {
        availableWidth >= 840.dp -> 410.dp
        availableWidth >= 600.dp -> 375.dp
        else -> 340.dp
    }

    fun heroCarouselHeight(availableWidth: Dp): Dp = when {
        availableWidth >= 840.dp -> 520.dp
        availableWidth >= 600.dp -> 470.dp
        else -> 580.dp
    }
}
