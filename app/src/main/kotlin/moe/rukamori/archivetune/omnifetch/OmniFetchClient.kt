/*
 * Sudoic (2026) | Live OmniFetch Companion Bridge (REST + Auto-Discovery + Pull to Phone)
 * Connects directly to Apersonwithtoenail/OmniFetch running on PC / Linux / macOS / Windows / Docker.
 * SPDX-License-Identifier: GPL-3.0
 */

package moe.rukamori.archivetune.omnifetch

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.runtime.Immutable
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.models.MediaMetadata
import org.json.JSONObject
import timber.log.Timber
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URL
import java.util.Locale

@Immutable
data class OmniFetchHealth(
    val version: String,
    val lanUrl: String,
    val downloadDir: String,
    val hasYtDlp: Boolean,
    val hasFfmpeg: Boolean,
)

@Immutable
data class OmniFetchLibraryItem(
    val filename: String,
    val title: String,
    val artist: String,
    val album: String,
    val ext: String,
    val kind: String,
    val size: Long,
    val sizeText: String,
    val hasCover: Boolean,
    val hasLyrics: Boolean,
    val streamUrl: String,
    val downloadUrl: String,
    val coverUrl: String,
    val lyricsUrl: String,
) {
    val mediaId: String
        get() = "omnifetch_${filename.hashCode().toUInt().toString(16)}"

    fun resolvedStreamUrl(baseUrl: String): String = OmniFetchClient.joinUrl(baseUrl, streamUrl)

    fun resolvedDownloadUrl(baseUrl: String): String = OmniFetchClient.joinUrl(baseUrl, downloadUrl)

    fun resolvedCoverUrl(baseUrl: String): String? =
        if (hasCover && coverUrl.isNotBlank()) OmniFetchClient.joinUrl(baseUrl, coverUrl) else null

    fun resolvedLyricsUrl(baseUrl: String): String = OmniFetchClient.joinUrl(baseUrl, lyricsUrl)

    fun toMediaItem(baseUrl: String): MediaItem {
        val fullStream = resolvedStreamUrl(baseUrl)
        val fullCover = resolvedCoverUrl(baseUrl)
        val appMeta =
            MediaMetadata(
                id = mediaId,
                title = title,
                artists = listOf(MediaMetadata.Artist(id = null, name = artist.ifBlank { "OmniFetch" })),
                duration = -1,
                thumbnailUrl = fullCover,
                album = album.takeIf { it.isNotBlank() }?.let { MediaMetadata.Album(id = it, title = it) },
            )
        val m3Meta =
            androidx.media3.common.MediaMetadata
                .Builder()
                .setTitle(title)
                .setArtist(artist.ifBlank { "OmniFetch" })
                .setAlbumTitle(album.takeIf { it.isNotBlank() })
                .setArtworkUri(fullCover?.toUri())
                .setIsPlayable(true)
                .build()
        return MediaItem
            .Builder()
            .setMediaId(mediaId)
            .setUri(fullStream.toUri())
            .setMimeType(OmniFetchClient.mimeForExtension(ext))
            .setTag(appMeta)
            .setMediaMetadata(m3Meta)
            .build()
    }
}

@Immutable
data class OmniFetchSearchResult(
    val url: String,
    val title: String,
    val uploader: String,
    val duration: String,
    val durationSec: Int,
    val thumbnail: String,
    val badge: String,
    val isOfficial: Boolean,
    val isBestMatch: Boolean,
)

@Immutable
data class OmniFetchTaskStatus(
    val taskId: String,
    val status: String,
    val progress: Int,
    val stage: String,
    val filename: String,
    val error: String? = null,
)

object OmniFetchClient {
    private const val CONNECT_TIMEOUT_MS = 4_000
    private const val READ_TIMEOUT_MS = 25_000
    private const val PROBE_TIMEOUT_MS = 260

    fun normalizeBaseUrl(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isBlank()) return ""
        val withScheme =
            if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
                trimmed
            } else {
                "http://$trimmed"
            }
        val withoutScheme = withScheme.substringAfter("://")
        return if (!withoutScheme.contains(':') && !withoutScheme.contains('/')) {
            "$withScheme:8080"
        } else {
            withScheme
        }
    }

    suspend fun checkHealth(baseUrl: String): OmniFetchHealth? =
        withContext(Dispatchers.IO) {
            val base = normalizeBaseUrl(baseUrl)
            if (base.isBlank()) return@withContext null
            val body = httpGetText("$base/api/health", connectTimeoutMs = CONNECT_TIMEOUT_MS, readTimeoutMs = 4_000)
                ?: return@withContext null
            runCatching {
                val json = JSONObject(body)
                if (!json.optString("app").equals("omnifetch", ignoreCase = true)) return@runCatching null
                val deps = json.optJSONObject("deps")
                OmniFetchHealth(
                    version = json.optString("version", "1.0"),
                    lanUrl = json.optString("lanUrl", base),
                    downloadDir = json.optString("downloadDir", ""),
                    hasYtDlp = deps?.optBoolean("yt_dlp", true) ?: true,
                    hasFfmpeg = deps?.optBoolean("ffmpeg", true) ?: true,
                )
            }.getOrNull()
        }

    /**
     * Fast parallel LAN scan across the current Wi-Fi /24 subnet on port 8080 to find a running
     * OmniFetch server automatically without typing an IP address.
     */
    suspend fun autoDiscoverOnLan(): String? =
        withContext(Dispatchers.IO) {
            val candidates = LinkedHashSet<String>()
            val localIp = findLocalIpv4()
            if (localIp != null) {
                val prefix = localIp.substringBeforeLast('.')
                candidates.add("http://$localIp:8080")
                for (host in 1..254) {
                    val ip = "$prefix.$host"
                    if (ip != localIp) candidates.add("http://$ip:8080")
                }
            }
            candidates.add("http://127.0.0.1:8080")

            val chunks = candidates.chunked(32)
            for (batch in chunks) {
                val found =
                    coroutineScope {
                        batch
                            .map { url ->
                                async(Dispatchers.IO) {
                                    val resp = httpGetText("$url/api/health", connectTimeoutMs = PROBE_TIMEOUT_MS, readTimeoutMs = 400)
                                    if (resp != null && resp.contains("\"omnifetch\"", ignoreCase = true)) url else null
                                }
                            }.awaitAll()
                            .firstOrNull { it != null }
                    }
                if (found != null) return@withContext found
            }
            null
        }

    suspend fun fetchLibrary(baseUrl: String): List<OmniFetchLibraryItem> =
        withContext(Dispatchers.IO) {
            val base = normalizeBaseUrl(baseUrl)
            if (base.isBlank()) return@withContext emptyList()
            val body = httpGetText("$base/api/library") ?: return@withContext emptyList()
            runCatching {
                val root = JSONObject(body)
                val arr = root.optJSONArray("items") ?: return@runCatching emptyList()
                buildList(arr.length()) {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val kind = obj.optString("kind", "audio")
                        if (kind != "audio") continue
                        add(
                            OmniFetchLibraryItem(
                                filename = obj.optString("filename"),
                                title = obj.optString("title").ifBlank { obj.optString("filename") },
                                artist = obj.optString("artist", "OmniFetch"),
                                album = obj.optString("album", ""),
                                ext = obj.optString("ext", "M4A"),
                                kind = kind,
                                size = obj.optLong("size", 0L),
                                sizeText = obj.optString("sizeText", ""),
                                hasCover = obj.optBoolean("hasCover", false),
                                hasLyrics = obj.optBoolean("hasLyrics", false),
                                streamUrl = obj.optString("streamUrl", ""),
                                downloadUrl = obj.optString("downloadUrl", ""),
                                coverUrl = obj.optString("coverUrl", ""),
                                lyricsUrl = obj.optString("lyricsUrl", ""),
                            ),
                        )
                    }
                }
            }.getOrDefault(emptyList())
        }

    suspend fun search(
        baseUrl: String,
        query: String,
    ): Result<List<OmniFetchSearchResult>> =
        withContext(Dispatchers.IO) {
            val base = normalizeBaseUrl(baseUrl)
            if (base.isBlank()) return@withContext Result.failure(IllegalArgumentException("No OmniFetch server URL"))
            val payload = JSONObject().put("query", query.trim()).toString()
            val response = httpPostJson("$base/api/search", payload)
                ?: return@withContext Result.failure(IllegalStateException("OmniFetch search failed"))
            runCatching {
                val root = JSONObject(response)
                if (root.has("error")) error(root.optString("error"))
                val arr = root.optJSONArray("results") ?: return@runCatching emptyList()
                buildList(arr.length()) {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        add(
                            OmniFetchSearchResult(
                                url = obj.optString("url"),
                                title = obj.optString("title"),
                                uploader = obj.optString("uploader"),
                                duration = obj.optString("duration"),
                                durationSec = obj.optInt("durationSec", 0),
                                thumbnail = obj.optString("thumbnail"),
                                badge = obj.optString("badge"),
                                isOfficial = obj.optBoolean("isOfficial", false),
                                isBestMatch = obj.optBoolean("isBestMatch", false),
                            ),
                        )
                    }
                }
            }
        }

    suspend fun startDownload(
        baseUrl: String,
        url: String,
        audioFormat: String = "original",
        title: String? = null,
        artist: String? = null,
        album: String? = null,
        thumbnailUrl: String? = null,
        durationSec: Int = 0,
    ): Result<String> =
        withContext(Dispatchers.IO) {
            val base = normalizeBaseUrl(baseUrl)
            if (base.isBlank()) return@withContext Result.failure(IllegalArgumentException("Configure OmniFetch URL first"))
            val meta =
                JSONObject().apply {
                    if (!title.isNullOrBlank()) put("title", title)
                    if (!artist.isNullOrBlank()) put("artist", artist)
                    if (!album.isNullOrBlank()) put("album", album)
                }
            val body =
                JSONObject().apply {
                    put("url", url.trim())
                    put("mode", "audio")
                    put("audioFormat", audioFormat.lowercase(Locale.US))
                    put("embedTags", true)
                    put("embedLyrics", true)
                    put("saveLrc", true)
                    if (!thumbnailUrl.isNullOrBlank()) put("thumbnail", thumbnailUrl)
                    if (durationSec > 0) put("durationSec", durationSec)
                    if (meta.length() > 0) put("meta", meta)
                }
            val resp = httpPostJson("$base/api/download", body.toString())
                ?: return@withContext Result.failure(IllegalStateException("Could not reach OmniFetch server"))
            runCatching {
                val json = JSONObject(resp)
                if (json.has("error")) error(json.optString("error"))
                val tid = json.optString("taskId")
                if (tid.isBlank()) error("No taskId returned")
                tid
            }
        }

    suspend fun pollTask(
        baseUrl: String,
        taskId: String,
    ): OmniFetchTaskStatus? =
        withContext(Dispatchers.IO) {
            val base = normalizeBaseUrl(baseUrl)
            if (base.isBlank() || taskId.isBlank()) return@withContext null
            val resp = httpGetText("$base/api/status/$taskId", connectTimeoutMs = 3_000, readTimeoutMs = 4_000)
                ?: return@withContext null
            runCatching {
                val json = JSONObject(resp)
                OmniFetchTaskStatus(
                    taskId = taskId,
                    status = json.optString("status", "running"),
                    progress = json.optInt("progress", 0),
                    stage = json.optString("stage", "Working…"),
                    filename = json.optString("filename", ""),
                    error = json.optString("error").takeIf { it.isNotBlank() },
                )
            }.getOrNull()
        }

    suspend fun fetchLyricsText(
        baseUrl: String,
        item: OmniFetchLibraryItem,
    ): String? =
        withContext(Dispatchers.IO) {
            if (!item.hasLyrics && item.lyricsUrl.isBlank()) return@withContext null
            val url = item.resolvedLyricsUrl(normalizeBaseUrl(baseUrl))
            val text = httpGetText(url, connectTimeoutMs = 3_000, readTimeoutMs = 5_000) ?: return@withContext null
            val trimmed = text.trim()
            if (trimmed.startsWith("{")) {
                runCatching {
                    JSONObject(trimmed).optString("lyrics").takeIf { it.isNotBlank() }
                }.getOrNull()
            } else {
                trimmed.takeIf { it.isNotBlank() }
            }
        }

    /**
     * Downloads a tagged audio file directly from OmniFetch on PC into `Music/Sudoic/OmniFetch/`
     * via Android MediaStore, plus saves matching `.lrc` synced lyrics alongside it when present.
     */
    suspend fun pullTrackToPhone(
        context: Context,
        baseUrl: String,
        item: OmniFetchLibraryItem,
    ): Result<String> =
        withContext(Dispatchers.IO) {
            val base = normalizeBaseUrl(baseUrl)
            val url = item.resolvedDownloadUrl(base)
            val mime = mimeForExtension(item.ext)
            val relPath = "${Environment.DIRECTORY_MUSIC}/Sudoic/OmniFetch"
            val safeFileName = item.filename.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "${item.title}.${item.ext.lowercase(Locale.US)}" }

            var conn: HttpURLConnection? = null
            runCatching {
                conn =
                    (URL(url).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 10_000
                        readTimeout = 45_000
                        instanceFollowRedirects = true
                    }
                if (conn!!.responseCode !in 200..299) {
                    error("HTTP ${conn!!.responseCode}")
                }
                val resolver = context.contentResolver
                val values =
                    ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, safeFileName)
                        put(MediaStore.MediaColumns.MIME_TYPE, mime)
                        put(MediaStore.Audio.Media.TITLE, item.title)
                        put(MediaStore.Audio.Media.ARTIST, item.artist)
                        if (item.album.isNotBlank()) put(MediaStore.Audio.Media.ALBUM, item.album)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
                            put(MediaStore.MediaColumns.IS_PENDING, 1)
                        }
                    }
                val uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                    ?: error("MediaStore insert failed")
                try {
                    resolver.openOutputStream(uri)?.use { out ->
                        conn!!.inputStream.use { input ->
                            input.copyTo(out, bufferSize = 65_536)
                        }
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        resolver.update(
                            uri,
                            ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
                            null,
                            null,
                        )
                    }
                } catch (t: Throwable) {
                    resolver.delete(uri, null, null)
                    throw t
                }

                // Also save synced .lrc sidecar if available
                val lrc = fetchLyricsText(base, item)
                if (!lrc.isNullOrBlank() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val lrcName = safeFileName.substringBeforeLast('.') + ".lrc"
                    runCatching {
                        val lrcValues =
                            ContentValues().apply {
                                put(MediaStore.MediaColumns.DISPLAY_NAME, lrcName)
                                put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                                put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
                            }
                        resolver.insert(MediaStore.Files.getContentUri("external"), lrcValues)?.let { lrcUri ->
                            resolver.openOutputStream(lrcUri)?.use { it.write(lrc.toByteArray(Charsets.UTF_8)) }
                        }
                    }
                }
                safeFileName
            }.also {
                runCatching { conn?.disconnect() }
            }
        }

    private fun httpGetText(
        urlStr: String,
        connectTimeoutMs: Int = CONNECT_TIMEOUT_MS,
        readTimeoutMs: Int = READ_TIMEOUT_MS,
    ): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn =
                (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = connectTimeoutMs
                    readTimeout = readTimeoutMs
                    instanceFollowRedirects = true
                }
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (e: Exception) {
            Timber.tag("OmniFetch").d(e, "GET %s failed", urlStr)
            null
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    private fun httpPostJson(
        urlStr: String,
        jsonBody: String,
    ): String? {
        var conn: HttpURLConnection? = null
        return try {
            val bytes = jsonBody.toByteArray(Charsets.UTF_8)
            conn =
                (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setRequestProperty("Content-Length", bytes.size.toString())
                }
            conn.outputStream.use { it.write(bytes) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
        } catch (e: Exception) {
            Timber.tag("OmniFetch").w(e, "POST %s failed", urlStr)
            null
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    private fun findLocalIpv4(): String? =
        runCatching {
            NetworkInterface.getNetworkInterfaces()
                ?.toList()
                .orEmpty()
                .asSequence()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.toList().asSequence() }
                .filterIsInstance<Inet4Address>()
                .filterNot { it.isLoopbackAddress }
                .sortedByDescending { it.isSiteLocalAddress }
                .map { it.hostAddress }
                .firstOrNull()
        }.getOrNull()

    internal fun joinUrl(
        base: String,
        path: String,
    ): String {
        if (path.startsWith("http://", ignoreCase = true) || path.startsWith("https://", ignoreCase = true)) {
            return path
        }
        val cleanBase = base.trimEnd('/')
        val cleanPath = if (path.startsWith('/')) path else "/$path"
        return "$cleanBase$cleanPath"
    }

    internal fun mimeForExtension(ext: String): String =
        when (ext.lowercase(Locale.US)) {
            "flac" -> "audio/flac"
            "mp3" -> "audio/mpeg"
            "opus", "ogg" -> "audio/ogg"
            "wav" -> "audio/x-wav"
            "webm" -> "audio/webm"
            else -> "audio/mp4"
        }
}
