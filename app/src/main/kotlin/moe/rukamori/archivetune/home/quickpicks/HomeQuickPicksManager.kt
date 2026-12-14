/*
 * Sudoic (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.home.quickpicks

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.constants.QuickPicks
import moe.rukamori.archivetune.constants.QuickPicksKey
import moe.rukamori.archivetune.constants.SmartTasteEnabledKey
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.db.entities.Song
import moe.rukamori.archivetune.extensions.toEnum
import moe.rukamori.archivetune.utils.OfflineModeState
import moe.rukamori.archivetune.utils.dataStore
import moe.rukamori.archivetune.utils.reportException
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
class HomeQuickPicksManager
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val database: MusicDatabase,
    ) {
        private val quickPicksMode =
            context.dataStore.data
                .map {
                    it[QuickPicksKey].toEnum(QuickPicks.QUICK_PICKS)
                }.distinctUntilChanged()

        private val smartTasteEnabled =
            context.dataStore.data
                .map { it[SmartTasteEnabledKey] ?: true }
                .distinctUntilChanged()

        private val _quickPicks = MutableStateFlow<List<Song>?>(null)

        fun observe(scope: CoroutineScope): StateFlow<List<Song>?> {
            scope.launch(Dispatchers.IO) {
                combine(
                    quickPicksMode,
                    smartTasteEnabled,
                    OfflineModeState.isOfflineFlow,
                ) { mode, smartTaste, offline ->
                    Triple(mode, smartTaste, offline)
                }.flatMapLatest { (mode, smartTaste, offline) ->
                    when (mode) {
                        QuickPicks.QUICK_PICKS -> {
                            database
                                .quickPicks()
                                .distinctUntilSongIdsChanged()
                                .map { songs -> quickPicksWithFallback(songs, smartTaste, offline) }
                        }

                        QuickPicks.LAST_LISTEN -> {
                            lastListenQuickPicksFlow(smartTaste, offline)
                        }

                        QuickPicks.DONT_SHOW -> {
                            flowOf(null)
                        }
                    }
                }.catch { throwable ->
                    reportException(throwable)
                    emit(quickPicksWithFallback(emptyList(), smartTasteEnabled = true, offlineOnly = OfflineModeState.isOffline))
                }.collect { picks ->
                    _quickPicks.value = picks
                }
            }
            return _quickPicks.asStateFlow()
        }

        suspend fun refresh(): List<Song>? =
            withContext(Dispatchers.IO) {
                val smartTaste = smartTasteEnabled.first()
                val offline = OfflineModeState.isOffline
                val picks =
                    when (quickPicksMode.first()) {
                        QuickPicks.QUICK_PICKS -> {
                            quickPicksWithFallback(database.quickPicks().first(), smartTaste, offline)
                        }

                        QuickPicks.LAST_LISTEN -> {
                            lastListenQuickPicksFlow(smartTaste, offline).first()
                        }

                        QuickPicks.DONT_SHOW -> {
                            null
                        }
                    }
                _quickPicks.value = picks
                picks
            }

        private fun List<Song>.filterOfflineIfNeeded(offlineOnly: Boolean): List<Song> =
            if (!offlineOnly) {
                this
            } else {
                filter { it.song.isLocal || it.song.dateDownload != null }
            }

        private fun List<Song>.toQuickPickSample(
            smartTasteEnabled: Boolean,
            offlineOnly: Boolean,
        ): List<Song> {
            val filtered = filterOfflineIfNeeded(offlineOnly)
            if (smartTasteEnabled) {
                return SmartTasteEngine.rankSongs(context, filtered, limit = 20)
            }
            return filtered
                .filter { song -> song.artists.none { it.blockedAt != null } }
                .distinctBy { it.id }
                .shuffled()
                .take(20)
        }

        private fun List<Song>.hasSameSongIdsAs(other: List<Song>): Boolean {
            if (size != other.size) return false

            val ids = HashSet<String>(size)
            for (song in this) {
                ids += song.id
            }
            for (song in other) {
                if (!ids.remove(song.id)) return false
            }
            return ids.isEmpty()
        }

        private fun Flow<List<Song>>.distinctUntilSongIdsChanged(): Flow<List<Song>> =
            distinctUntilChanged { old, new -> old.hasSameSongIdsAs(new) }

        private suspend fun quickPicksWithFallback(
            primary: List<Song>,
            smartTasteEnabled: Boolean,
            offlineOnly: Boolean,
        ): List<Song> {
            // Unify streamed/downloaded history + local device songs into one candidate pool
            val localSongs = runCatching { database.localSongs().first() }.getOrDefault(emptyList())
            val unifiedPrimary =
                if (smartTasteEnabled || offlineOnly) {
                    val recent = runCatching { database.recentSongs(limit = 60).first() }.getOrDefault(emptyList())
                    (primary + recent + localSongs).distinctBy { it.id }
                } else {
                    primary
                }

            val primaryPicks = unifiedPrimary.toQuickPickSample(smartTasteEnabled, offlineOnly)
            if (primaryPicks.isNotEmpty()) return primaryPicks

            val recentPicks = database.recentSongs(limit = 60).first().toQuickPickSample(smartTasteEnabled, offlineOnly)
            if (recentPicks.isNotEmpty()) return recentPicks

            return (database.allSongs().first() + localSongs).toQuickPickSample(smartTasteEnabled, offlineOnly)
        }

        private fun lastListenQuickPicksFlow(
            smartTasteEnabled: Boolean,
            offlineOnly: Boolean,
        ): Flow<List<Song>> =
            database
                .lastEventSongId()
                .distinctUntilChanged()
                .flatMapLatest { lastSongId ->
                    flow {
                        if (!lastSongId.isNullOrBlank() && database.hasRelatedSongs(lastSongId)) {
                            val relatedSongs =
                                database
                                    .getRelatedSongs(lastSongId)
                                    .first()
                                    .toQuickPickSample(smartTasteEnabled, offlineOnly)
                            if (relatedSongs.isNotEmpty()) {
                                emit(relatedSongs)
                                return@flow
                            }
                        }

                        emitAll(
                            database
                                .quickPicks()
                                .distinctUntilSongIdsChanged()
                                .map { songs -> quickPicksWithFallback(songs, smartTasteEnabled, offlineOnly) },
                        )
                    }
                }
    }
