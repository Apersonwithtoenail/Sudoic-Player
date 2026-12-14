/*
 * Sudoic (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.utils

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import moe.rukamori.archivetune.constants.OfflineModeKey

/**
 * Global reactive state for Sudoic's 1-tap Offline Mode.
 * When enabled, all background prefetching, lyrics fetching, Home network feeds,
 * and online radio pagination stop immediately to burn zero network data.
 */
object OfflineModeState {
    private val _isOffline = MutableStateFlow(false)
    val isOfflineFlow: StateFlow<Boolean> = _isOffline.asStateFlow()

    @Volatile
    var isOffline: Boolean = false
        private set

    fun setOffline(enabled: Boolean) {
        isOffline = enabled
        _isOffline.value = enabled
    }
}

fun Context.isOfflineModeEnabled(): Boolean =
    OfflineModeState.isOffline || dataStore.get(OfflineModeKey, false)
