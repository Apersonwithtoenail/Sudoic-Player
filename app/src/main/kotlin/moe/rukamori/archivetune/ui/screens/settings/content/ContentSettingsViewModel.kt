/*
 * Sudoic (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.ui.screens.settings

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.db.entities.LyricsEntity
import moe.rukamori.archivetune.lyrics.LyricsHelper
import moe.rukamori.archivetune.models.toMediaMetadata
import moe.rukamori.archivetune.utils.OfflineModeState
import timber.log.Timber
import javax.inject.Inject

@Immutable
data class OfflineLyricsCacheProgress(
    val isRunning: Boolean = false,
    val processed: Int = 0,
    val total: Int = 0,
    val newlyCached: Int = 0,
    val statusText: String? = null,
)

@HiltViewModel
class ContentSettingsViewModel
    @Inject
    constructor(
        private val lyricsHelper: LyricsHelper,
        private val database: MusicDatabase,
    ) : ViewModel() {
        private val _offlineLyricsProgress = MutableStateFlow(OfflineLyricsCacheProgress())
        val offlineLyricsProgress: StateFlow<OfflineLyricsCacheProgress> = _offlineLyricsProgress.asStateFlow()
        private var cacheJob: Job? = null

        fun clearLyricsCache() {
            cacheJob?.cancel()
            cacheJob = null
            _offlineLyricsProgress.value = OfflineLyricsCacheProgress()
            viewModelScope.launch(Dispatchers.IO) {
                lyricsHelper.clearCache()
                database.query {
                    clearAllLyrics()
                }
            }
        }

        fun cacheOfflineLyricsForLibrary() {
            if (_offlineLyricsProgress.value.isRunning) {
                cacheJob?.cancel()
                cacheJob = null
                _offlineLyricsProgress.value =
                    _offlineLyricsProgress.value.copy(
                        isRunning = false,
                        statusText = "Cancelled (${_offlineLyricsProgress.value.newlyCached} saved)",
                    )
                return
            }

            if (OfflineModeState.isOffline) {
                _offlineLyricsProgress.value =
                    OfflineLyricsCacheProgress(
                        isRunning = false,
                        statusText = "Turn off Offline Mode first to fetch missing lyrics",
                    )
                return
            }

            cacheJob =
                viewModelScope.launch(Dispatchers.IO) {
                    _offlineLyricsProgress.value =
                        OfflineLyricsCacheProgress(
                            isRunning = true,
                            statusText = "Scanning library for uncached lyrics…",
                        )
                    try {
                        val librarySongs = database.songsByRowIdAsc().first()
                        val likedSongs = database.likedSongsByRowIdAsc().first()
                        val candidates = (likedSongs + librarySongs).distinctBy { it.id }

                        val missing =
                            candidates.filter { song ->
                                val existing = database.lyrics(song.id).first()
                                existing == null || existing.lyrics.isBlank() || existing.lyrics == LyricsEntity.LYRICS_NOT_FOUND
                            }

                        if (missing.isEmpty()) {
                            _offlineLyricsProgress.value =
                                OfflineLyricsCacheProgress(
                                    isRunning = false,
                                    processed = candidates.size,
                                    total = candidates.size,
                                    newlyCached = 0,
                                    statusText = "All ${candidates.size} library tracks already have offline lyrics",
                                )
                            return@launch
                        }

                        var processed = 0
                        var saved = 0
                        val total = missing.size
                        for (song in missing) {
                            if (!isActive || OfflineModeState.isOffline) break
                            _offlineLyricsProgress.value =
                                OfflineLyricsCacheProgress(
                                    isRunning = true,
                                    processed = processed,
                                    total = total,
                                    newlyCached = saved,
                                    statusText = "Caching ${processed + 1}/$total • ${song.song.title}",
                                )
                            val fetched =
                                runCatching {
                                    lyricsHelper.getLyrics(song.toMediaMetadata())
                                }.getOrNull()
                            if (!fetched.isNullOrBlank() && fetched != LyricsEntity.LYRICS_NOT_FOUND) {
                                database.query {
                                    insertLyricsIfAbsent(
                                        id = song.id,
                                        lyrics = fetched,
                                    )
                                }
                                saved++
                            }
                            processed++
                        }

                        _offlineLyricsProgress.value =
                            OfflineLyricsCacheProgress(
                                isRunning = false,
                                processed = processed,
                                total = total,
                                newlyCached = saved,
                                statusText = "Done! Saved offline lyrics for $saved of $total tracks",
                            )
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Timber.tag("OfflineLyricsCache").w(e, "Batch offline lyrics cache failed")
                        _offlineLyricsProgress.value =
                            _offlineLyricsProgress.value.copy(
                                isRunning = false,
                                statusText = "Stopped: ${e.message ?: "network error"}",
                            )
                    }
                }
        }
    }
