/*
 * Sudoic (2026) | InterTune-inspired Radio & SkipSimilar Engine
 * Deduplicates song versions, tracks session kept/skipped signals, and re-ranks radio/Home items.
 * SPDX-License-Identifier: GPL-3.0
 */

package moe.rukamori.archivetune.playback.queue

import androidx.media3.common.MediaItem
import moe.rukamori.archivetune.extensions.metadata
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Pure-Kotlin radio & recommendation helper inspired by InterTune's `RadioPage` and `SkipSimilar`.
 *
 * - Normalizes song titles to a canonical [versionKey] so duplicate uploads (official audio, music
 *   video, live, lyrics, slowed/reverb) do not repeat inside the same radio queue or Home shelves.
 * - Tracks session-level kept vs skipped songs/artists so skipped tracks and artists are pushed
 *   down or filtered out while enjoyed tracks/artists stay favored.
 */
object InterTuneRadioEngine {
    private const val MAX_SESSION_ITEMS = 120
    private const val SKIP_THRESHOLD_MS = 22_000L
    private const val KEEP_THRESHOLD_RATIO = 0.55

    private val bracketRegex = Regex("""[\(\[\{][^\)\]\}]*[\)\]\}]""")
    private val featRegex = Regex("""\b(feat|ft|featuring)\.?\s+.*$""", RegexOption.IGNORE_CASE)
    private val suffixNoiseRegex =
        Regex(
            """\s*[-–—]\s*(official\s*(music\s*)?video|official\s*audio|lyric\s*video|lyrics|audio|video|hd|4k|remaster(ed)?|live|slowed(\s*\+\s*reverb)?|sped\s*up|radio\s*edit|explicit|clean).*$""",
            RegexOption.IGNORE_CASE,
        )
    private val nonAlnumRegex = Regex("""[^\p{L}\p{N}]+""")

    private val reachedIds = ConcurrentHashMap.newKeySet<String>()
    private val reachedVersions = ConcurrentHashMap.newKeySet<String>()

    private val skippedIds = ConcurrentHashMap.newKeySet<String>()
    private val skippedVersions = ConcurrentHashMap.newKeySet<String>()
    private val artistScore = ConcurrentHashMap<String, Int>()
    private val keptSeedOrder = ArrayDeque<String>()

    /** Canonical version key (`normalizedTitle|normalizedFirstArtist`), or null when empty. */
    fun versionKey(
        title: String?,
        artist: String?,
    ): String? {
        if (title.isNullOrBlank()) return null
        val baseTitle =
            title
                .replace(bracketRegex, " ")
                .replace(featRegex, " ")
                .replace(suffixNoiseRegex, " ")
                .lowercase(Locale.ROOT)
                .replace(nonAlnumRegex, " ")
                .trim()
        if (baseTitle.isEmpty()) return null
        val firstArtist =
            artist
                ?.substringBefore(",")
                ?.substringBefore("&")
                ?.substringBefore(" x ")
                ?.lowercase(Locale.ROOT)
                ?.replace(nonAlnumRegex, " ")
                ?.trim()
                .orEmpty()
        return "$baseTitle|$firstArtist"
    }

    /** Record the outcome when playback transitions away from a track. */
    fun recordPlaybackOutcome(
        songId: String,
        title: String?,
        artistNames: List<String>,
        playedMs: Long,
        durationMs: Long,
    ) {
        if (songId.isBlank()) return
        val version = versionKey(title, artistNames.firstOrNull())
        val isSkipped =
            if (durationMs > 0L) {
                playedMs < SKIP_THRESHOLD_MS && playedMs < (durationMs * 0.35).toLong()
            } else {
                playedMs in 1_000L until SKIP_THRESHOLD_MS
            }
        val isKept =
            if (durationMs > 0L) {
                playedMs >= (durationMs * KEEP_THRESHOLD_RATIO).toLong() || playedMs >= 60_000L
            } else {
                playedMs >= 45_000L
            }

        trimIfNeeded()
        reachedIds.add(songId)
        if (version != null) reachedVersions.add(version)

        if (isSkipped) {
            skippedIds.add(songId)
            if (version != null) skippedVersions.add(version)
            artistNames.forEach { name ->
                val norm = name.lowercase(Locale.ROOT).trim()
                if (norm.isNotEmpty()) {
                    artistScore[norm] = ((artistScore[norm] ?: 0) - 1).coerceIn(-6, 8)
                }
            }
        } else if (isKept) {
            skippedIds.remove(songId)
            if (version != null) skippedVersions.remove(version)
            artistNames.forEach { name ->
                val norm = name.lowercase(Locale.ROOT).trim()
                if (norm.isNotEmpty()) {
                    artistScore[norm] = ((artistScore[norm] ?: 0) + 1).coerceIn(-6, 8)
                }
            }
            synchronized(keptSeedOrder) {
                keptSeedOrder.remove(songId)
                keptSeedOrder.addFirst(songId)
                while (keptSeedOrder.size > 16) keptSeedOrder.removeLast()
            }
        }
    }

    fun isRecentlySkipped(
        songId: String,
        title: String? = null,
        artist: String? = null,
    ): Boolean {
        if (songId in skippedIds) return true
        val version = versionKey(title, artist)
        return version != null && version in skippedVersions
    }

    /** Most recent songs the user actually listened through (not skipped). */
    fun recentKeptSeedIds(limit: Int = 4): List<String> =
        synchronized(keptSeedOrder) {
            keptSeedOrder.take(limit)
        }

    /**
     * Filter duplicate IDs / duplicate versions and softly re-rank candidate [MediaItem]s
     * using session artist affinity & skip memory (preserving YouTube's order within ties).
     */
    fun filterAndRank(
        items: List<MediaItem>,
        existingIds: Set<String> = emptySet(),
        existingVersions: Set<String> = emptySet(),
    ): List<MediaItem> {
        if (items.isEmpty()) return items
        val seenIds = HashSet<String>(existingIds)
        val seenVersions = HashSet<String>(existingVersions)
        val fresh = ArrayList<MediaItem>(items.size)

        for (item in items) {
            val id = item.mediaId
            if (id.isBlank()) continue
            val meta = item.metadata
            val version = versionKey(meta?.title, meta?.artists?.firstOrNull()?.name)
            if (!seenIds.add(id)) continue
            if (version != null && !seenVersions.add(version)) continue
            fresh.add(item)
        }

        if (fresh.size <= 2) return fresh

        // Keep original index as secondary key; bump affinity artists up and skipped tracks down.
        return fresh
            .withIndex()
            .sortedByDescending { (index, item) ->
                val meta = item.metadata
                val firstArtist = meta?.artists?.firstOrNull()?.name
                val skippedPenalty = if (isRecentlySkipped(item.mediaId, meta?.title, firstArtist)) -100 else 0
                val affinity =
                    meta
                        ?.artists
                        ?.maxOfOrNull { artistScore[it.name.lowercase(Locale.ROOT).trim()] ?: 0 }
                        ?: 0
                val baseRank = 1.0 / (1.0 + index / 10.0)
                (skippedPenalty * 10.0) + (affinity * 0.28) + baseRank
            }.map { it.value }
    }

    private fun trimIfNeeded() {
        if (reachedIds.size > MAX_SESSION_ITEMS) reachedIds.clear()
        if (reachedVersions.size > MAX_SESSION_ITEMS) reachedVersions.clear()
        if (skippedIds.size > MAX_SESSION_ITEMS) skippedIds.clear()
        if (skippedVersions.size > MAX_SESSION_ITEMS) skippedVersions.clear()
    }
}
