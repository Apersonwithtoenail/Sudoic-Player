/*
 * Sudoic (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.ui.screens.home

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import kotlinx.coroutines.CoroutineScope
import moe.rukamori.archivetune.LocalPlayerAwareWindowInsets
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.OfflineModeKey
import moe.rukamori.archivetune.constants.SmartTasteEnabledKey
import moe.rukamori.archivetune.home.HomeAction
import moe.rukamori.archivetune.home.HomeUiState
import moe.rukamori.archivetune.models.MediaMetadata
import moe.rukamori.archivetune.playback.PlayerConnection
import moe.rukamori.archivetune.ui.component.ExpressivePullToRefreshBox
import moe.rukamori.archivetune.ui.component.MenuState
import moe.rukamori.archivetune.ui.component.carousel.LocalHeroScrollProgress
import moe.rukamori.archivetune.ui.scaffold.BindHeaderScroll
import moe.rukamori.archivetune.ui.theme.LocalLiquidGlassConfig
import moe.rukamori.archivetune.ui.theme.liquidGlass
import moe.rukamori.archivetune.ui.utils.SnapLayoutInfoProvider
import moe.rukamori.archivetune.utils.OfflineModeState
import moe.rukamori.archivetune.utils.rememberPreference

@OptIn(
    ExperimentalFoundationApi::class,
    ExperimentalMaterial3ExpressiveApi::class,
)
@Composable
internal fun HomeContent(
    uiState: HomeUiState,
    mediaMetadata: MediaMetadata?,
    isPlaying: Boolean,
    navController: NavController,
    playerConnection: PlayerConnection,
    menuState: MenuState,
    scope: CoroutineScope,
    lazyListState: LazyListState,
    forgottenFavoritesGridState: LazyGridState,
    onAction: (HomeAction) -> Unit,
    modifier: Modifier = Modifier,
    headerScrollConnection: NestedScrollConnection? = null,
) {
    Box(modifier = modifier.fillMaxSize()) {
        ExpressivePullToRefreshBox(
            isRefreshing = uiState.isRefreshing,
            onRefresh = { onAction(HomeAction.Refresh) },
            modifier = Modifier.fillMaxSize(),
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val forgottenItemWidthFactor = if (maxWidth * 0.475f >= 320.dp) 0.475f else 0.9f
                val forgottenItemWidth = maxWidth.coerceAtMost(HomeFeedMaxWidth) * forgottenItemWidthFactor
                val forgottenSnapLayoutInfoProvider =
                    remember(forgottenFavoritesGridState, forgottenItemWidthFactor) {
                        SnapLayoutInfoProvider(
                            lazyGridState = forgottenFavoritesGridState,
                            positionInLayout = { layoutSize, itemSize ->
                                layoutSize * forgottenItemWidthFactor / 2f - itemSize / 2f
                            },
                        )
                    }

                val mediaContext =
                    remember(mediaMetadata, isPlaying, navController, playerConnection, menuState, scope) {
                        HomeFeedMediaContext(
                            mediaMetadata = mediaMetadata,
                            isPlaying = isPlaying,
                            navController = navController,
                            playerConnection = playerConnection,
                            menuState = menuState,
                            scope = scope,
                        )
                    }

                val isFilterActive = uiState.selectedChip != null
                val context = LocalContext.current
                val (offlineModeEnabled, setOfflineModeEnabled) = rememberPreference(OfflineModeKey, defaultValue = false)
                val (smartTasteEnabled, setSmartTasteEnabled) = rememberPreference(SmartTasteEnabledKey, defaultValue = true)
                val insetsPadding = LocalPlayerAwareWindowInsets.current.asPaddingValues()
                val isHeroMode = uiState.quickPicksDisplayMode == moe.rukamori.archivetune.constants.QuickPicksDisplayMode.HERO
                val isHeroPresent = isHeroMode && !isFilterActive && uiState.quickPicks.isNotEmpty()

                val headerScrollProgress = BindHeaderScroll(
                    connection = headerScrollConnection,
                    lazyListState = lazyListState,
                    hasCollapsibleHeader = isHeroPresent,
                    collapseDistance = 360.dp,
                    standardThreshold = 48.dp,
                )

                LazyColumn(
                    state = lazyListState,
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        start = insetsPadding.calculateLeftPadding(LocalLayoutDirection.current),
                        top = if (isHeroPresent) 0.dp else insetsPadding.calculateTopPadding(),
                        end = insetsPadding.calculateRightPadding(LocalLayoutDirection.current),
                        bottom = insetsPadding.calculateBottomPadding(),
                    ),
                    modifier = Modifier
                        .widthIn(max = HomeFeedMaxWidth)
                        .fillMaxWidth()
                        .align(Alignment.TopCenter),
                ) {
                    if (uiState.quickPicksDisplayMode != moe.rukamori.archivetune.constants.QuickPicksDisplayMode.HERO) {
                        homeCategoryChipsSection(
                            uiState = uiState,
                            onAction = onAction,
                        )
                    }

                    if (!isFilterActive && uiState.quickPicks.isNotEmpty()) {
                        item(
                            key = "home_quick_picks",
                            contentType = "quick_picks",
                        ) {
                            CompositionLocalProvider(LocalHeroScrollProgress provides headerScrollProgress) {
                                QuickPicksSection(
                                    quickPicks = uiState.quickPicks,
                                    mediaMetadata = mediaMetadata,
                                    isPlaying = isPlaying,
                                    displayMode = uiState.quickPicksDisplayMode,
                                    navController = navController,
                                    playerConnection = playerConnection,
                                    menuState = menuState,
                                    modifier = Modifier.animateItem(),
                                )
                            }
                        }
                    }

                    item(
                        key = "home_sudoic_quick_controls",
                        contentType = "sudoic_quick_controls",
                    ) {
                        val liquidGlass = LocalLiquidGlassConfig.current
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val onToggleOffline = {
                                val next = !offlineModeEnabled
                                OfflineModeState.setOffline(next)
                                setOfflineModeEnabled(next)
                                onAction(HomeAction.Refresh)
                                Toast
                                    .makeText(
                                        context,
                                        if (next) "Offline Mode ON • Zero network data" else "Online Mode restored",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                            }
                            val onOpenLocal = { navController.navigate("local_songs") }
                            val onOpenOmniFetch = { navController.navigate("omnifetch") }
                            val onToggleSmartTaste = {
                                val next = !smartTasteEnabled
                                setSmartTasteEnabled(next)
                                onAction(HomeAction.Refresh)
                                Toast
                                    .makeText(
                                        context,
                                        if (next) "On-Device Smart Taste ON" else "Smart Taste OFF",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                            }

                            if (liquidGlass.enabled) {
                                HomeLiquidGlassPill(
                                    label = if (offlineModeEnabled) "Offline ON" else "Offline Mode",
                                    iconRes = R.drawable.offline,
                                    selected = offlineModeEnabled,
                                    activeContainerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.78f),
                                    activeContentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                                    activeTintColor = MaterialTheme.colorScheme.tertiary,
                                    onClick = onToggleOffline,
                                )
                                HomeLiquidGlassPill(
                                    label = "Local & Folders",
                                    iconRes = R.drawable.library_music,
                                    selected = false,
                                    activeContainerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f),
                                    activeContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    activeTintColor = MaterialTheme.colorScheme.primary,
                                    onClick = onOpenLocal,
                                )
                                HomeLiquidGlassPill(
                                    label = "OmniFetch",
                                    iconRes = R.drawable.download,
                                    selected = false,
                                    activeContainerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f),
                                    activeContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    activeTintColor = MaterialTheme.colorScheme.primary,
                                    onClick = onOpenOmniFetch,
                                )
                                HomeLiquidGlassPill(
                                    label = if (smartTasteEnabled) "Smart Taste" else "Smart Taste Off",
                                    iconRes = R.drawable.auto_awesome,
                                    selected = smartTasteEnabled,
                                    activeContainerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.78f),
                                    activeContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                    activeTintColor = MaterialTheme.colorScheme.secondary,
                                    onClick = onToggleSmartTaste,
                                )
                            } else {
                                FilterChip(
                                    selected = offlineModeEnabled,
                                    onClick = onToggleOffline,
                                    leadingIcon = {
                                        Icon(
                                            painter = painterResource(R.drawable.offline),
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    },
                                    label = { Text(if (offlineModeEnabled) "Offline ON" else "Offline Mode") },
                                    colors =
                                        FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                            selectedLabelColor = MaterialTheme.colorScheme.onTertiaryContainer,
                                            selectedLeadingIconColor = MaterialTheme.colorScheme.onTertiaryContainer,
                                        ),
                                )

                                FilterChip(
                                    selected = false,
                                    onClick = onOpenLocal,
                                    leadingIcon = {
                                        Icon(
                                            painter = painterResource(R.drawable.library_music),
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    },
                                    label = { Text("Local & Folders") },
                                )

                                FilterChip(
                                    selected = false,
                                    onClick = onOpenOmniFetch,
                                    leadingIcon = {
                                        Icon(
                                            painter = painterResource(R.drawable.download),
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    },
                                    label = { Text("OmniFetch") },
                                )

                                FilterChip(
                                    selected = smartTasteEnabled,
                                    onClick = onToggleSmartTaste,
                                    leadingIcon = {
                                        Icon(
                                            painter = painterResource(R.drawable.auto_awesome),
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    },
                                    label = { Text(if (smartTasteEnabled) "Smart Taste" else "Smart Taste Off") },
                                    colors =
                                        FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                            selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                            selectedLeadingIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                        ),
                                )
                            }
                        }
                    }

                    if (uiState.quickPicksDisplayMode == moe.rukamori.archivetune.constants.QuickPicksDisplayMode.HERO) {
                        homeCategoryChipsSection(
                            uiState = uiState,
                            onAction = onAction,
                        )
                    }

                    homeCommunitySection(
                        uiState = uiState,
                        mediaContext = mediaContext,
                    )

                    if (!isFilterActive) {
                        homeSimilarRecommendationsSection(
                            uiState = uiState,
                            mediaContext = mediaContext,
                        )

                        if (uiState.speedDialItems.isNotEmpty()) {
                            sectionSpacer("speed_dial")
                            item(
                                key = "home_speed_dial_header",
                                contentType = "section_header",
                            ) {
                                HomeSectionHeader(
                                    title = stringResource(R.string.speed_dial),
                                    modifier = Modifier.animateItem(),
                                )
                            }
                            item(
                                key = "home_speed_dial",
                                contentType = "speed_dial",
                            ) {
                                SpeedDialSection(
                                    speedDialItems = uiState.speedDialItems,
                                    mediaMetadata = mediaMetadata,
                                    isPlaying = isPlaying,
                                    navController = navController,
                                    playerConnection = playerConnection,
                                    menuState = menuState,
                                    scope = scope,
                                    modifier = Modifier.animateItem(),
                                )
                            }
                        }

                        if (uiState.keepListening.isNotEmpty()) {
                            sectionSpacer("keep_listening")
                            item(
                                key = "home_keep_listening_header",
                                contentType = "section_header",
                            ) {
                                HomeSectionHeader(
                                    title = stringResource(R.string.keep_listening),
                                    modifier = Modifier.animateItem(),
                                )
                            }
                            item(
                                key = "home_keep_listening",
                                contentType = "media_shelf",
                            ) {
                                KeepListeningSection(
                                    keepListening = uiState.keepListening,
                                    mediaMetadata = mediaMetadata,
                                    isPlaying = isPlaying,
                                    navController = navController,
                                    playerConnection = playerConnection,
                                    menuState = menuState,
                                    scope = scope,
                                    modifier = Modifier.animateItem(),
                                )
                            }
                        }

                        if (uiState.accountPlaylists.isNotEmpty()) {
                            sectionSpacer("account_playlists")
                            item(
                                key = "home_account_playlists",
                                contentType = "media_shelf",
                            ) {
                                Column(modifier = Modifier.animateItem()) {
                                    AccountPlaylistsTitle(
                                        accountName = uiState.accountName,
                                        accountImageUrl = uiState.accountImageUrl,
                                        onClick = { navController.navigate("account") },
                                    )
                                    AccountPlaylistsSection(
                                        accountPlaylists = uiState.accountPlaylists,
                                        mediaMetadata = mediaMetadata,
                                        isPlaying = isPlaying,
                                        navController = navController,
                                        playerConnection = playerConnection,
                                        menuState = menuState,
                                        scope = scope,
                                    )
                                }
                            }
                        }

                        homeForgottenFavoritesSection(
                            uiState = uiState,
                            mediaContext = mediaContext,
                            forgottenItemWidth = forgottenItemWidth,
                            forgottenFavoritesGridState = forgottenFavoritesGridState,
                            forgottenSnapLayoutInfoProvider = forgottenSnapLayoutInfoProvider,
                        )
                    }

                    homeRemoteSections(
                        uiState = uiState,
                        mediaContext = mediaContext,
                    )

                    homeLoadingMoreItem(
                        isLoadingMore = uiState.isLoadingMore,
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeLiquidGlassPill(
    label: String,
    iconRes: Int,
    selected: Boolean,
    activeContainerColor: Color,
    activeContentColor: Color,
    activeTintColor: Color,
    onClick: () -> Unit,
) {
    val containerColor =
        if (selected) {
            activeContainerColor
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.80f)
        }
    val contentColor =
        if (selected) {
            activeContentColor
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        }

    Row(
        modifier =
            Modifier
                .height(36.dp)
                .clip(CircleShape)
                .background(containerColor, CircleShape)
                .clickable(onClick = onClick)
                .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = contentColor,
        )
    }
}
