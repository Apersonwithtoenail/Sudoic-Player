/*
 * Sudoic (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.home.recommendations

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.aicontentfilter.FilterAiContentUseCase
import moe.rukamori.archivetune.aicontentfilter.LoadAiContentFilterPolicyUseCase
import moe.rukamori.archivetune.constants.HideExplicitKey
import moe.rukamori.archivetune.constants.HideVideoKey
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.extensions.filterBlockedArtists
import moe.rukamori.archivetune.innertube.YouTube
import moe.rukamori.archivetune.innertube.models.SongItem
import moe.rukamori.archivetune.innertube.models.WatchEndpoint
import moe.rukamori.archivetune.innertube.models.YTItem
import moe.rukamori.archivetune.innertube.models.filterExplicit
import moe.rukamori.archivetune.innertube.models.filterVideo
import moe.rukamori.archivetune.models.SimilarRecommendation
import moe.rukamori.archivetune.playback.queue.InterTuneRadioEngine
import moe.rukamori.archivetune.utils.OfflineModeState
import moe.rukamori.archivetune.utils.dataStore
import moe.rukamori.archivetune.utils.get
import moe.rukamori.archivetune.utils.isLowDataModeActive
import javax.inject.Inject

class HomeSimilarRecommendationsUseCase
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val database: MusicDatabase,
        private val loadAiContentFilterPolicy: LoadAiContentFilterPolicyUseCase,
        private val filterAiContent: FilterAiContentUseCase,
    ) {
        companion object {
            private const val CACHE_TTL_MS = 3L * 60L * 1000L
            private const val MAX_ARTIST_SEEDS = 2
            private const val MAX_SONG_SEEDS = 4

            @Volatile
            private var cachedResult: List<SimilarRecommendation>? = null
            @Volatile
            private var cachedAtMs: Long = 0L
        }

        suspend operator fun invoke(forceRefresh: Boolean = false): List<SimilarRecommendation> =
            withContext(Dispatchers.IO) {
                val now = System.currentTimeMillis()
                val existing = cachedResult
                if (!forceRefresh && existing != null && (now - cachedAtMs) < CACHE_TTL_MS) {
                    return@withContext existing
                }

                // Skip heavy extra recommendation fan-out in Offline Mode or Low Data Mode.
                if (OfflineModeState.isOffline || context.isLowDataModeActive()) {
                    return@withContext existing.orEmpty()
                }

                val hideExplicit = context.dataStore.get(HideExplicitKey, false)
                val hideVideo = context.dataStore.get(HideVideoKey, false)
                val blockedArtistIds = database.getBlockedArtistIds().toSet()
                val aiContentFilterPolicy = loadAiContentFilterPolicy()
                val fromTimeStamp = now - 86400000L * 30
                val knownSongIds = database.mostPlayedSongs(0L, limit = 200).first().map { it.id }.toSet()

                var topArtists =
                    database
                        .mostPlayedArtists(fromTimeStamp, limit = 10)
                        .first()
                        .filter { it.artist.blockedAt == null && it.artist.isYouTubeArtist }
                if (topArtists.isEmpty()) {
                    topArtists =
                        database
                            .mostPlayedArtists(0L, limit = 10)
                            .first()
                            .filter { it.artist.blockedAt == null && it.artist.isYouTubeArtist }
                }

                val keptIds = InterTuneRadioEngine.recentKeptSeedIds(limit = 4).toSet()
                val recentSongs =
                    database
                        .events()
                        .first()
                        .asSequence()
                        .map { it.song }
                        .filterNot { InterTuneRadioEngine.isRecentlySkipped(it.id, it.title, it.artists.firstOrNull()?.name) }
                        .distinctBy { it.id }
                        .sortedByDescending { if (it.id in keptIds) 1 else 0 }
                        .take(6)
                        .toList()

                var topSongs =
                    (
                        recentSongs +
                            database.mostPlayedSongs(fromTimeStamp, limit = 10).first()
                    ).filterNot { InterTuneRadioEngine.isRecentlySkipped(it.id, it.title, it.artists.firstOrNull()?.name) }
                        .distinctBy { it.id }
                if (topSongs.isEmpty()) {
                    topSongs = database.mostPlayedSongs(0L, limit = 10).first()
                }

                val combined =
                    coroutineScope {
                        val artistJobs =
                            topArtists
                                .shuffled()
                                .take(MAX_ARTIST_SEEDS)
                                .map { artist ->
                                    async {
                                        val items = mutableListOf<YTItem>()
                                        YouTube.artist(artist.id).onSuccess { page ->
                                            items +=
                                                page.sections
                                                    .getOrNull(page.sections.size - 2)
                                                    ?.items
                                                    .orEmpty()
                                            items +=
                                                page.sections
                                                    .lastOrNull()
                                                    ?.items
                                                    .orEmpty()
                                        }
                                        val filtered =
                                            filterAiContent(
                                                items
                                                    .filterExplicit(hideExplicit)
                                                    .filterVideo(hideVideo)
                                                    .filterBlockedArtists(blockedArtistIds)
                                                    .filterNot { it.id in knownSongIds },
                                                aiContentFilterPolicy,
                                            ).shuffled()
                                        if (filtered.isEmpty()) null else SimilarRecommendation(title = artist, items = filtered)
                                    }
                                }

                        val songJobs =
                            topSongs
                                .shuffled()
                                .take(MAX_SONG_SEEDS)
                                .map { song ->
                                    async {
                                        val endpoint =
                                            YouTube.next(WatchEndpoint(videoId = song.id)).getOrNull()?.relatedEndpoint
                                                ?: return@async null
                                        val page = YouTube.related(endpoint).getOrNull() ?: return@async null
                                        val seenVersions = HashSet<String>()
                                        val filtered =
                                            filterAiContent(
                                                (
                                                    page.songs.shuffled().take(10) +
                                                        page.albums.shuffled().take(4) +
                                                        page.artists.shuffled().take(4) +
                                                        page.playlists.shuffled().take(4)
                                                ).filterExplicit(hideExplicit)
                                                    .filterVideo(hideVideo)
                                                    .filterBlockedArtists(blockedArtistIds)
                                                    .filterNot { it.id in knownSongIds }
                                                    .filterNot { InterTuneRadioEngine.isRecentlySkipped(it.id, it.title) }
                                                    .filter { item ->
                                                        val v = InterTuneRadioEngine.versionKey(item.title, null)
                                                        v == null || seenVersions.add(v)
                                                    },
                                                aiContentFilterPolicy,
                                            ).shuffled()
                                        if (filtered.isEmpty()) null else SimilarRecommendation(title = song, items = filtered)
                                    }
                                }

                        val resolvedArtist = (artistJobs.awaitAll() + songJobs.awaitAll()).filterNotNull()

                        // Assemble a cross-lane "Discover something new" row of strictly never-heard songs
                        // using InterTune's 5-lane quota & diversity engine.
                        val heardIds = knownSongIds + recentSongs.map { it.id }
                        val heardVersions =
                            (recentSongs + topSongs)
                                .mapNotNull { InterTuneRadioEngine.versionKey(it.title, it.artists.firstOrNull()?.name) }
                                .toSet()
                        val exploreCandidates =
                            resolvedArtist
                                .flatMap { rec ->
                                    rec.items.filterIsInstance<SongItem>().mapIndexed { idx, songItem ->
                                        val isNeverHeard =
                                            songItem.id !in heardIds &&
                                                (InterTuneRadioEngine.versionKey(songItem.title, songItem.artists.firstOrNull()?.name) !in heardVersions)
                                        RecommendationCandidate(
                                            song = songItem,
                                            lane =
                                                if (isNeverHeard) {
                                                    RecommendationLane.EXPLORE
                                                } else {
                                                    RecommendationLane.RELATED
                                                },
                                            score = 1.0 - (idx * 0.03),
                                            reason =
                                                if (isNeverHeard) {
                                                    "New to you"
                                                } else {
                                                    "Because you played ${rec.title.title}"
                                                },
                                            seedId = rec.title.id,
                                            artistId = songItem.artists.firstOrNull()?.id,
                                        )
                                    }
                                }
                        val discoverItems =
                            InterTuneLaneEngine
                                .assembleRow(
                                    candidatesByLane = exploreCandidates.groupBy { it.lane },
                                    rowSize = 12,
                                    mode = RecommendationMode.DISCOVER,
                                    heardSongIds = heardIds,
                                    heardVersionKeys = heardVersions,
                                ).map { it.song }

                        val orderedShelves =
                            resolvedArtist.sortedByDescending { rec ->
                                if (rec.title.id in keptIds) 1 else 0
                            }
                        if (discoverItems.isNotEmpty() && topSongs.isNotEmpty()) {
                            listOf(
                                SimilarRecommendation(
                                    title = topSongs.first(),
                                    items = discoverItems,
                                ),
                            ) + orderedShelves
                        } else {
                            orderedShelves
                        }
                    }

                if (combined.isNotEmpty()) {
                    cachedResult = combined
                    cachedAtMs = System.currentTimeMillis()
                }
                combined
            }
    }
