/*
 * Sudoic (2026) | Ported from InterTune's 5-lane recommendation engine
 * (com.dd3boh.outertune.engine.Lanes / EngineRow / HeardSet)
 * SPDX-License-Identifier: GPL-3.0
 */

package moe.rukamori.archivetune.home.recommendations

import moe.rukamori.archivetune.innertube.models.SongItem
import moe.rukamori.archivetune.playback.queue.InterTuneRadioEngine
import kotlin.math.floor
import kotlin.random.Random

enum class RecommendationMode(val label: String) {
    AUTO("Auto"),
    DISCOVER("Discover"),
    FAVOURITES("Favourites"),
    FOCUS("Focus"),
}

enum class RecommendationLane {
    EXPLORE,
    RELATED,
    AGAIN,
    ARTIST,
    REDISCOVER,
}

data class RecommendationCandidate(
    val song: SongItem,
    val lane: RecommendationLane,
    val score: Double,
    val reason: String,
    val seedId: String? = null,
    val artistId: String? = null,
    val groupKey: String =
        InterTuneRadioEngine.versionKey(song.title, song.artists.firstOrNull()?.name)
            ?: song.id,
)

data class AssembledRecommendation(
    val song: SongItem,
    val lane: RecommendationLane,
    val reason: String,
)

/**
 * Port of InterTune's `quotas()` and `Assembly` from `Lanes.kt`.
 *
 * - Splits a row across 5 lanes (`EXPLORE`, `RELATED`, `AGAIN`, `ARTIST`, `REDISCOVER`)
 *   using largest-remainder quotas.
 * - Mode shifts the lead lane:
 *   - [RecommendationMode.DISCOVER]: 100% never-heard tracks.
 *   - [RecommendationMode.FAVOURITES]: leads with `AGAIN`.
 *   - [RecommendationMode.FOCUS]: leads with `RELATED`.
 *   - [RecommendationMode.AUTO]: balanced mix across all 5 lanes.
 * - Enforces diversity: no duplicate `versionKey`, max [maxPerArtist] per artist,
 *   max [maxPerSeed] related tracks from the same seed song.
 */
object InterTuneLaneEngine {
    private const val DEFAULT_MAX_PER_ARTIST = 2
    private const val DEFAULT_MAX_PER_SEED = 3
    private const val DEFAULT_COLUMNS = 4

    private const val EXPLORE_SHARE = 0.25
    private const val RELATED_SHARE = 0.35
    private const val AGAIN_SHARE = 0.16
    private const val ARTIST_SHARE = 0.14
    private const val REDISCOVER_SHARE = 0.10

    fun computeQuotas(
        rowSize: Int,
        mode: RecommendationMode = RecommendationMode.AUTO,
        leadCards: Int = (rowSize * 0.5).toInt().coerceAtLeast(1),
    ): Map<RecommendationLane, Int> {
        if (rowSize <= 0) return emptyMap()
        if (mode == RecommendationMode.DISCOVER) {
            return RecommendationLane.entries.associateWith {
                if (it == RecommendationLane.EXPLORE) rowSize else 0
            }
        }

        val shares =
            mapOf(
                RecommendationLane.EXPLORE to EXPLORE_SHARE,
                RecommendationLane.RELATED to RELATED_SHARE,
                RecommendationLane.AGAIN to AGAIN_SHARE,
                RecommendationLane.ARTIST to ARTIST_SHARE,
                RecommendationLane.REDISCOVER to REDISCOVER_SHARE,
            )

        val lead: RecommendationLane? =
            when (mode) {
                RecommendationMode.FAVOURITES -> RecommendationLane.AGAIN
                RecommendationMode.FOCUS -> RecommendationLane.RELATED
                RecommendationMode.AUTO, RecommendationMode.DISCOVER -> null
            }

        if (lead != null) {
            val leadCount = leadCards.coerceIn(0, rowSize)
            val others = shares.filterKeys { it != lead }
            val total = others.values.sum().takeIf { it > 0.0 } ?: 1.0
            val restCards = rowSize - leadCount
            val out = others.mapValues { (_, s) -> floor(s / total * restCards).toInt() }.toMutableMap()
            var left = restCards - out.values.sum()
            val byRemainder = others.keys.sortedByDescending { others[it]!! / total * restCards - out[it]!! }
            for (lane in byRemainder) {
                if (left <= 0) break
                out[lane] = (out[lane] ?: 0) + 1
                left--
            }
            out[lead] = leadCount
            return shares.keys.associateWith { out[it] ?: 0 }
        }

        val out = shares.mapValues { (_, s) -> floor(s * rowSize).toInt() }.toMutableMap()
        var left = rowSize - out.values.sum()
        val byRemainder = shares.keys.sortedByDescending { shares[it]!! * rowSize - out[it]!! }
        for (lane in byRemainder) {
            if (left <= 0) break
            out[lane] = (out[lane] ?: 0) + 1
            left--
        }
        return out
    }

    fun assembleRow(
        candidatesByLane: Map<RecommendationLane, List<RecommendationCandidate>>,
        rowSize: Int,
        mode: RecommendationMode = RecommendationMode.AUTO,
        heardSongIds: Set<String> = emptySet(),
        heardVersionKeys: Set<String> = emptySet(),
        maxPerArtist: Int = DEFAULT_MAX_PER_ARTIST,
        maxPerSeed: Int = DEFAULT_MAX_PER_SEED,
        columns: Int = DEFAULT_COLUMNS,
        random: Random = Random.Default,
    ): List<AssembledRecommendation> {
        if (rowSize <= 0) return emptyList()

        val sortedLanes =
            candidatesByLane.mapValues { (lane, list) ->
                val filtered =
                    if (mode == RecommendationMode.DISCOVER && lane == RecommendationLane.EXPLORE) {
                        list.filter { it.song.id !in heardSongIds && it.groupKey !in heardVersionKeys }
                    } else {
                        list
                    }
                filtered
                    .sortedByDescending { it.score }
                    .let { ranked ->
                        // Keep top half deterministic, lightly shuffle the tail for freshness.
                        if (ranked.size <= 4) {
                            ranked
                        } else {
                            val headCount = ranked.size / 2
                            ranked.take(headCount) + ranked.drop(headCount).shuffled(random)
                        }
                    }
            }

        val quotas = computeQuotas(rowSize, mode).toMutableMap()
        val used = HashMap<RecommendationLane, Int>()
        val takenGroups = HashSet<String>()
        val takenIds = HashSet<String>()
        val perArtist = HashMap<String, Int>()
        val perSeed = HashMap<String, Int>()
        val placed = ArrayList<RecommendationCandidate>(rowSize)

        fun allowed(candidate: RecommendationCandidate, slot: Int): Boolean {
            if (candidate.song.id in takenIds) return false
            if (candidate.groupKey in takenGroups) return false
            val artistKey = candidate.artistId ?: candidate.song.artists.firstOrNull()?.name?.lowercase()
            if (artistKey != null && candidate.lane != RecommendationLane.AGAIN) {
                if ((perArtist[artistKey] ?: 0) >= maxPerArtist) return false
                val col = slot / columns
                val colStart = col * columns
                if (placed.drop(colStart).any {
                        (it.artistId ?: it.song.artists.firstOrNull()?.name?.lowercase()) == artistKey
                    }
                ) {
                    return false
                }
            }
            if (candidate.lane == RecommendationLane.RELATED && candidate.seedId != null) {
                if ((perSeed[candidate.seedId] ?: 0) >= maxPerSeed) return false
            }
            return true
        }

        fun pickFrom(lane: RecommendationLane, slot: Int): RecommendationCandidate? {
            val pool = sortedLanes[lane].orEmpty()
            return pool.firstOrNull { allowed(it, slot) }
        }

        fun record(candidate: RecommendationCandidate) {
            placed.add(candidate)
            takenIds.add(candidate.song.id)
            takenGroups.add(candidate.groupKey)
            used[candidate.lane] = (used[candidate.lane] ?: 0) + 1
            val artistKey = candidate.artistId ?: candidate.song.artists.firstOrNull()?.name?.lowercase()
            if (artistKey != null) {
                perArtist[artistKey] = (perArtist[artistKey] ?: 0) + 1
            }
            if (candidate.lane == RecommendationLane.RELATED && candidate.seedId != null) {
                perSeed[candidate.seedId] = (perSeed[candidate.seedId] ?: 0) + 1
            }
        }

        // Round 1: interleave one card from each lane that has quota.
        for (lane in RecommendationLane.entries) {
            if (placed.size >= rowSize) break
            if ((quotas[lane] ?: 0) <= 0) continue
            pickFrom(lane, placed.size)?.let(::record)
        }

        // Round 2: pick whichever lane is furthest behind its quota.
        while (placed.size < rowSize) {
            val nextLane =
                RecommendationLane.entries
                    .filter { (quotas[it] ?: 0) > (used[it] ?: 0) }
                    .maxByOrNull { (quotas[it] ?: 0) - (used[it] ?: 0) }
                    ?: break
            val picked = pickFrom(nextLane, placed.size)
            if (picked != null) {
                record(picked)
            } else {
                quotas[nextLane] = used[nextLane] ?: 0
            }
        }

        // Round 3: fill any remaining slots from whichever lane still has fresh candidates.
        while (placed.size < rowSize) {
            var added = false
            for (lane in RecommendationLane.entries) {
                if (mode == RecommendationMode.DISCOVER && lane != RecommendationLane.EXPLORE) continue
                val picked = pickFrom(lane, placed.size)
                if (picked != null) {
                    record(picked)
                    added = true
                    break
                }
            }
            if (!added) break
        }

        return placed.map { candidate ->
            AssembledRecommendation(
                song = candidate.song,
                lane = candidate.lane,
                reason = candidate.reason,
            )
        }
    }
}
