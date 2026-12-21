/*
 * Sudoic (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.playback.queues

import androidx.media3.common.MediaItem
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.extensions.toMediaItem
import moe.rukamori.archivetune.innertube.YouTube
import moe.rukamori.archivetune.innertube.models.WatchEndpoint
import moe.rukamori.archivetune.models.MediaMetadata
import moe.rukamori.archivetune.playback.queue.InterTuneRadioEngine

class YouTubeQueue(
    internal var endpoint: WatchEndpoint,
    override val preloadItem: MediaMetadata? = null,
    internal val followAutomixPreview: Boolean = true,
    private val expandToFullQueueWhenAutoLoadMoreDisabled: Boolean = false,
) : Queue {
    private var continuation: String? = null

    override suspend fun getInitialStatus(): Queue.Status {
        val nextResult =
            withContext(IO) {
                YouTube
                    .next(
                        endpoint = endpoint,
                        continuation = continuation,
                        followAutomixPreview = followAutomixPreview,
                    ).getOrThrow()
            }
        endpoint = nextResult.endpoint
        continuation = nextResult.continuation
        var mappedItems = nextResult.items.map { it.toMediaItem() }
        // InterTune RadioLadder-style fallback: if next() only returned 1 song on a song radio,
        // fetch related tracks so playback never stops after a single song.
        if (followAutomixPreview && mappedItems.size <= 1) {
            val relatedEndpoint = nextResult.relatedEndpoint
            if (relatedEndpoint != null) {
                val relatedSongs =
                    withContext(IO) {
                        YouTube.related(relatedEndpoint).getOrNull()?.songs.orEmpty()
                    }
                if (relatedSongs.isNotEmpty()) {
                    mappedItems = (mappedItems + relatedSongs.map { it.toMediaItem() })
                }
            }
        }
        val finalItems =
            if (followAutomixPreview) {
                val seedId = mappedItems.getOrNull(nextResult.currentIndex ?: 0)?.mediaId
                val rest = mappedItems.filter { it.mediaId != seedId }
                val rankedRest = InterTuneRadioEngine.filterAndRank(rest, existingIds = setOfNotNull(seedId))
                val seedItem = mappedItems.firstOrNull { it.mediaId == seedId }
                if (seedItem != null) listOf(seedItem) + rankedRest else rankedRest
            } else {
                mappedItems
            }
        return Queue.Status(
            title = nextResult.title,
            items = finalItems,
            mediaItemIndex = if (followAutomixPreview) 0 else (nextResult.currentIndex ?: 0),
        )
    }

    override fun hasNextPage(): Boolean = continuation != null

    override fun shouldExpandToFullQueueWhenAutoLoadMoreDisabled(): Boolean = expandToFullQueueWhenAutoLoadMoreDisabled

    override suspend fun nextPage(): List<MediaItem> {
        val nextResult =
            withContext(IO) {
                YouTube
                    .next(
                        endpoint = endpoint,
                        continuation = continuation,
                        followAutomixPreview = followAutomixPreview,
                    ).getOrThrow()
            }
        endpoint = nextResult.endpoint
        continuation = nextResult.continuation
        val rawItems = nextResult.items.map { it.toMediaItem() }
        return if (followAutomixPreview) {
            InterTuneRadioEngine.filterAndRank(rawItems)
        } else {
            rawItems
        }
    }

    companion object {
        fun playlist(
            endpoint: WatchEndpoint,
            preloadItem: MediaMetadata? = null,
        ) = YouTubeQueue(
            endpoint = endpoint,
            preloadItem = preloadItem,
            followAutomixPreview = false,
            expandToFullQueueWhenAutoLoadMoreDisabled = true,
        )

        fun radio(song: MediaMetadata) =
            YouTubeQueue(
                endpoint = WatchEndpoint(videoId = song.id),
                preloadItem = song,
                followAutomixPreview = true,
            )
    }
}
