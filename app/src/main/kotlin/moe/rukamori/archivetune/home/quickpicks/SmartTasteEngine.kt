/*
 * Sudoic (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.home.quickpicks

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import moe.rukamori.archivetune.db.entities.Song
import java.io.File
import java.util.Calendar
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.ln
import kotlin.random.Random

@Serializable
internal data class SongTasteSignal(
    val plays: Int = 0,
    val completions: Int = 0,
    val skips: Int = 0,
    val lastPlayedAtMs: Long = 0L,
    val bucketMask: Int = 0,
)

@Serializable
internal data class ArtistTasteSignal(
    val completions: Int = 0,
    val skips: Int = 0,
)

@Serializable
internal data class SmartTasteSnapshot(
    val songs: Map<String, SongTasteSignal> = emptyMap(),
    val artists: Map<String, ArtistTasteSignal> = emptyMap(),
)

/**
 * InterTune-inspired 100% on-device listening taste engine.
 * Learns from song completions, early skips, likes, artist affinity, and time-of-day
 * patterns — persisted locally without network calls or account login.
 */
object SmartTasteEngine {
    private const val FILE_NAME = "sudoic_smart_taste_v1.json"
    private const val MAX_TRACKED_SONGS = 600
    private const val MAX_TRACKED_ARTISTS = 250
    private const val MIN_SAVE_INTERVAL_MS = 5_000L

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json =
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = false
        }

    private val loaded = AtomicBoolean(false)
    private val lastSavedAtMs = AtomicLong(0L)
    private val songSignals = ConcurrentHashMap<String, SongTasteSignal>()
    private val artistSignals = ConcurrentHashMap<String, ArtistTasteSignal>()

    fun ensureLoaded(context: Context) {
        if (!loaded.compareAndSet(false, true)) return
        val file = File(context.applicationContext.filesDir, FILE_NAME)
        if (!file.isFile) return
        runCatching {
            val snapshot = json.decodeFromString<SmartTasteSnapshot>(file.readText(Charsets.UTF_8))
            songSignals.putAll(snapshot.songs)
            artistSignals.putAll(snapshot.artists)
        }
    }

    fun recordPlaybackOutcome(
        context: Context,
        songId: String,
        artistIds: List<String>,
        playedMs: Long,
        durationMs: Long,
    ) {
        if (songId.isBlank() || playedMs < 2_000L) return
        ensureLoaded(context)

        val now = System.currentTimeMillis()
        val bucketBit = 1 shl currentTimeBucket()
        val isCompletion =
            playedMs >= 90_000L ||
                (durationMs > 10_000L && playedMs.toDouble() / durationMs.toDouble() >= 0.68)
        val isEarlySkip =
            !isCompletion &&
                playedMs < 20_000L &&
                (durationMs <= 0L || playedMs.toDouble() / durationMs.toDouble() < 0.35)

        val prev = songSignals[songId] ?: SongTasteSignal()
        songSignals[songId] =
            prev.copy(
                plays = prev.plays + 1,
                completions = prev.completions + if (isCompletion) 1 else 0,
                skips = prev.skips + if (isEarlySkip) 1 else 0,
                lastPlayedAtMs = now,
                bucketMask = if (isCompletion) (prev.bucketMask or bucketBit) else prev.bucketMask,
            )

        if (isCompletion || isEarlySkip) {
            for (artistId in artistIds) {
                if (artistId.isBlank()) continue
                val prevArtist = artistSignals[artistId] ?: ArtistTasteSignal()
                artistSignals[artistId] =
                    prevArtist.copy(
                        completions = prevArtist.completions + if (isCompletion) 1 else 0,
                        skips = prevArtist.skips + if (isEarlySkip) 1 else 0,
                    )
            }
        }

        scheduleSave(context)
    }

    fun rankSongs(
        context: Context,
        candidates: List<Song>,
        limit: Int = 20,
    ): List<Song> {
        if (candidates.isEmpty()) return emptyList()
        ensureLoaded(context)

        val now = System.currentTimeMillis()
        val currentBucketBit = 1 shl currentTimeBucket()

        return candidates
            .asSequence()
            .filter { song -> song.artists.none { it.blockedAt != null } }
            .distinctBy { it.id }
            .map { song -> song to scoreSong(song, now, currentBucketBit) }
            .sortedByDescending { it.second }
            .take(limit)
            .map { it.first }
            .toList()
    }

    private fun scoreSong(
        song: Song,
        nowMs: Long,
        currentBucketBit: Int,
    ): Double {
        var score = 0.0

        if (song.song.liked) {
            score += 4.2
        }

        val totalPlayMinutes = (song.song.totalPlayTime.coerceAtLeast(0L) / 60_000.0)
        if (totalPlayMinutes > 0.0) {
            score += ln(1.0 + totalPlayMinutes) * 1.6
        }

        val signal = songSignals[song.id]
        if (signal != null) {
            score += signal.completions * 2.4
            score -= signal.skips * 2.8
            if ((signal.bucketMask and currentBucketBit) != 0) {
                score += 1.8
            }
            val elapsedMs = (nowMs - signal.lastPlayedAtMs).coerceAtLeast(0L)
            if (signal.lastPlayedAtMs > 0L) {
                when {
                    elapsedMs < 25L * 60_000L -> score -= 4.5 // fresh cooldown
                    elapsedMs in (2L * 86_400_000L)..(14L * 86_400_000L) -> score += 1.2 // rediscovery nudge
                }
            }
        }

        if (song.artists.isNotEmpty()) {
            var artistSum = 0.0
            for (artist in song.artists) {
                val aSig = artistSignals[artist.id] ?: continue
                artistSum += (aSig.completions * 0.9) - (aSig.skips * 0.8)
            }
            score += (artistSum / song.artists.size).coerceIn(-4.0, 6.0)
        }

        // Small exploration jitter so Quick Picks stays dynamic on refresh
        score += Random.nextDouble(0.0, 1.8)
        return score
    }

    private fun currentTimeBucket(): Int {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return when (hour) {
            in 5..10 -> 0 // Morning
            in 11..16 -> 1 // Afternoon
            in 17..21 -> 2 // Evening
            else -> 3 // Night
        }
    }

    private fun scheduleSave(context: Context) {
        val now = System.currentTimeMillis()
        val prev = lastSavedAtMs.get()
        if (now - prev < MIN_SAVE_INTERVAL_MS) return
        if (!lastSavedAtMs.compareAndSet(prev, now)) return

        val appCtx = context.applicationContext
        ioScope.launch {
            runCatching {
                val trimmedSongs =
                    songSignals.entries
                        .sortedByDescending { it.value.lastPlayedAtMs }
                        .take(MAX_TRACKED_SONGS)
                        .associate { it.key to it.value }
                val trimmedArtists =
                    artistSignals.entries
                        .sortedByDescending { it.value.completions + it.value.skips }
                        .take(MAX_TRACKED_ARTISTS)
                        .associate { it.key to it.value }
                val payload = json.encodeToString(SmartTasteSnapshot(trimmedSongs, trimmedArtists))
                val target = File(appCtx.filesDir, FILE_NAME)
                val tmp = File(appCtx.filesDir, "$FILE_NAME.tmp")
                tmp.writeText(payload, Charsets.UTF_8)
                if (!tmp.renameTo(target)) {
                    target.writeText(payload, Charsets.UTF_8)
                    tmp.delete()
                }
            }
        }
    }
}
