/*
 * Sudoic (2026) | Embedded LAN Media Proxy for FOSS Casting (DLNA / UPnP & FCast)
 * SPDX-License-Identifier: GPL-3.0
 */

package moe.rukamori.archivetune.cast

import android.content.Context
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.media3.common.MediaItem
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.header
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondOutputStream
import io.ktor.server.routing.get
import io.ktor.server.routing.head
import io.ktor.server.routing.routing
import timber.log.Timber
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.URL
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.min

/**
 * Lightweight Ktor CIO LAN HTTP server exposing both local device audio files (`file://`,
 * `content://`) and resolved remote streams (e.g. YouTube Music audio) with full HTTP byte-range
 * seeking (`206 Partial Content`), `HEAD` probing, and DLNA headers so TVs, speakers, and FCast
 * receivers can play any track in Sudoic without Google Play Services.
 */
internal class FossCastMediaServer(
    private val context: Context,
) {
    private companion object {
        const val HTTP_RANGE_NOT_SATISFIABLE = 416
        const val REMOTE_CONNECT_TIMEOUT_MS = 15_000
        const val REMOTE_READ_TIMEOUT_MS = 45_000
        const val DEFAULT_AUDIO_MIME = "audio/mp4"
        const val DEFAULT_IMAGE_MIME = "image/jpeg"
        const val MAX_CACHED_TOKENS = 24
    }

    private val servedItems = ConcurrentHashMap<String, ServedItem>()
    private val servedArtworks = ConcurrentHashMap<String, ServedAsset>()
    private var engine: EmbeddedServer<*, *>? = null
    private var port: Int = 0
    private var hostAddress: String? = null

    fun preparePayload(
        mediaItem: MediaItem,
        mediaItemResolver: CastMediaItemResolver?,
        startPositionMs: Long,
        durationMs: Long,
        playbackSpeed: Float,
    ): CastTrackPayload? {
        val uri = mediaItem.localConfiguration?.uri ?: return null
        val host = ensureStarted() ?: return null

        trimMapsIfNeeded()

        val token = UUID.randomUUID().toString()
        val rawMime = mediaItem.localConfiguration?.mimeType ?: inferMimeType(uri, DEFAULT_AUDIO_MIME)
        val mimeType = normalizeAudioMimeForCast(rawMime)

        servedItems[token] =
            ServedItem(
                mediaItem = mediaItem,
                uri = uri,
                mimeType = mimeType,
                mediaItemResolver = mediaItemResolver,
            )

        val artworkUrl = prepareArtworkUrl(mediaItem.mediaMetadata.artworkUri, host)
        val ext = extensionForMime(mimeType)
        val streamUrl = "http://$host:$port/cast/media/$token.$ext"

        val metadata = mediaItem.mediaMetadata
        return CastTrackPayload(
            mediaId = mediaItem.mediaId,
            streamUrl = streamUrl,
            mimeType = mimeType,
            title = metadata.title?.toString()?.takeIf { it.isNotBlank() } ?: "Sudoic Track",
            artist = metadata.artist?.toString()?.takeIf { it.isNotBlank() }
                ?: metadata.subtitle?.toString().orEmpty(),
            album = metadata.albumTitle?.toString().orEmpty(),
            artworkUrl = artworkUrl,
            durationMs = durationMs.coerceAtLeast(0L),
            startPositionMs = startPositionMs.coerceAtLeast(0L),
            playbackSpeed = playbackSpeed.coerceIn(0.25f, 3f),
        )
    }

    fun stop() {
        servedItems.clear()
        servedArtworks.clear()
        hostAddress = null
        port = 0
        val current = engine
        engine = null
        if (current != null) {
            runCatching { current.stop(500, 1500) }
                .onFailure { Timber.tag("FossCast").w(it, "Failed to stop LAN cast media server") }
        }
    }

    private fun trimMapsIfNeeded() {
        if (servedItems.size > MAX_CACHED_TOKENS) {
            val dropKeys = servedItems.keys.take(servedItems.size - MAX_CACHED_TOKENS / 2)
            dropKeys.forEach(servedItems::remove)
        }
        if (servedArtworks.size > MAX_CACHED_TOKENS) {
            val dropKeys = servedArtworks.keys.take(servedArtworks.size - MAX_CACHED_TOKENS / 2)
            dropKeys.forEach(servedArtworks::remove)
        }
    }

    private fun prepareArtworkUrl(
        artworkUri: Uri?,
        host: String,
    ): String? {
        if (artworkUri == null) return null
        val scheme = artworkUri.scheme?.lowercase(Locale.US)
        if (scheme == "http" || scheme == "https") return artworkUri.toString()
        if (scheme != "file" && scheme != "content" && scheme != "android.resource") return null
        val token = UUID.randomUUID().toString()
        val mime = inferMimeType(artworkUri, DEFAULT_IMAGE_MIME)
        servedArtworks[token] = ServedAsset(uri = artworkUri, mimeType = mime)
        return "http://$host:$port/cast/art/$token"
    }

    private fun ensureStarted(): String? {
        hostAddress?.let { existing ->
            if (engine != null && port > 0) return existing
        }
        val address = findLanIpv4Address() ?: return null
        val selectedPort = findFreePort()
        val started =
            runCatching {
                embeddedServer(CIO, port = selectedPort, host = "0.0.0.0") {
                    routing {
                        head("/cast/media/{token}") {
                            val token = call.parameters["token"]?.substringBefore('.')
                            val item = token?.let(servedItems::get)
                            if (item == null) {
                                call.respond(HttpStatusCode.NotFound)
                                return@head
                            }
                            call.response.header(HttpHeaders.AcceptRanges, "bytes")
                            call.response.header("transferMode.dlna.org", "Streaming")
                            call.response.header(
                                "contentFeatures.dlna.org",
                                "DLNA.ORG_OP=01;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000",
                            )
                            val probe = openItemSource(item, null)
                            if (probe == null) {
                                call.respond(HttpStatusCode.NotFound)
                                return@head
                            }
                            probe.use { src ->
                                src.length?.let { call.response.header(HttpHeaders.ContentLength, it.toString()) }
                                call.response.header(HttpHeaders.ContentType, src.mimeType)
                            }
                            call.respond(HttpStatusCode.OK)
                        }
                        get("/cast/media/{token}") {
                            val token = call.parameters["token"]?.substringBefore('.')
                            val item = token?.let(servedItems::get)
                            if (item == null) {
                                call.respond(HttpStatusCode.NotFound)
                                return@get
                            }
                            val source = openItemSource(item, call.request.header(HttpHeaders.Range))
                            if (source == null) {
                                call.respond(HttpStatusCode.NotFound)
                                return@get
                            }
                            call.respondSource(source)
                        }
                        get("/cast/art/{token}") {
                            val token = call.parameters["token"]
                            val asset = token?.let(servedArtworks::get)
                            if (asset == null) {
                                call.respond(HttpStatusCode.NotFound)
                                return@get
                            }
                            val source = openAssetSource(asset, call.request.header(HttpHeaders.Range))
                            if (source == null) {
                                call.respond(HttpStatusCode.NotFound)
                                return@get
                            }
                            call.respondSource(source)
                        }
                    }
                }.also { it.start(wait = false) }
            }.onFailure {
                Timber.tag("FossCast").w(it, "Unable to start FossCastMediaServer")
            }.getOrNull() ?: return null

        engine = started
        port = selectedPort
        hostAddress = address
        return address
    }

    private suspend fun ApplicationCall.respondSource(source: OpenSource) {
        if (source.status == HttpStatusCode.RequestedRangeNotSatisfiable) {
            source.contentRange?.let { response.header(HttpHeaders.ContentRange, it) }
            source.close()
            respond(HttpStatusCode.RequestedRangeNotSatisfiable)
            return
        }
        source.use { nonNullSource ->
            response.header(HttpHeaders.AcceptRanges, "bytes")
            response.header("transferMode.dlna.org", "Streaming")
            response.header(
                "contentFeatures.dlna.org",
                "DLNA.ORG_OP=01;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000",
            )
            nonNullSource.length?.let { response.header(HttpHeaders.ContentLength, it.toString()) }
            nonNullSource.contentRange?.let { response.header(HttpHeaders.ContentRange, it) }
            val parsedType =
                runCatching { ContentType.parse(nonNullSource.mimeType) }
                    .getOrDefault(ContentType.Audio.MP4)
            respondOutputStream(
                contentType = parsedType,
                status = nonNullSource.status,
            ) {
                nonNullSource.input.copyTo(this, bufferSize = 32 * 1024)
            }
        }
    }

    private fun openItemSource(
        item: ServedItem,
        rangeHeader: String?,
    ): OpenSource? {
        val scheme = item.uri.scheme?.lowercase(Locale.US)
        return when (scheme) {
            "file", "content", "android.resource" -> openAssetSource(ServedAsset(item.uri, item.mimeType), rangeHeader)
            else -> openRemoteResolvedSource(item, rangeHeader)
        }
    }

    private fun openAssetSource(
        asset: ServedAsset,
        rangeHeader: String?,
    ): OpenSource? {
        val scheme = asset.uri.scheme?.lowercase(Locale.US)
        return when (scheme) {
            "file" -> openFileSource(asset.uri, asset.mimeType, rangeHeader)
            "content", "android.resource" -> openContentSource(asset.uri, asset.mimeType, rangeHeader)
            else -> null
        }
    }

    private fun openFileSource(
        uri: Uri,
        mimeType: String,
        rangeHeader: String?,
    ): OpenSource? {
        val file = File(uri.path ?: return null).takeIf { it.isFile } ?: return null
        val length = file.length()
        val range = parseRange(rangeHeader, length)
        if (range == ParsedRange.Unsatisfiable) return OpenSource.unsatisfiable(length)
        val valid = range as? ParsedRange.Valid
        val start = valid?.start ?: 0L
        val end = valid?.end ?: (length - 1L).coerceAtLeast(-1L)
        val contentLength = if (end >= start) end - start + 1L else 0L
        return OpenSource(
            input = BoundedInputStream(file.inputStream().apply { skipFully(start) }, contentLength),
            length = contentLength,
            mimeType = mimeType,
            status = if (valid == null) HttpStatusCode.OK else HttpStatusCode.PartialContent,
            contentRange = valid?.let { "bytes $start-$end/$length" },
        )
    }

    private fun openContentSource(
        uri: Uri,
        mimeType: String,
        rangeHeader: String?,
    ): OpenSource? {
        val length = contentLength(uri)
        val range = parseRange(rangeHeader, length)
        if (range == ParsedRange.Unsatisfiable) return OpenSource.unsatisfiable(length)
        val valid = range as? ParsedRange.Valid
        val start = valid?.start ?: 0L
        val end = valid?.end ?: length?.minus(1L)
        val contentLength = end?.let { it - start + 1L }
        val input = context.contentResolver.openInputStream(uri) ?: return null
        input.skipFully(start)
        return OpenSource(
            input = BoundedInputStream(input, contentLength),
            length = contentLength ?: length,
            mimeType = mimeType,
            status = if (valid == null) HttpStatusCode.OK else HttpStatusCode.PartialContent,
            contentRange = if (valid != null && end != null && length != null) "bytes $start-$end/$length" else null,
        )
    }

    private fun openRemoteResolvedSource(
        item: ServedItem,
        rangeHeader: String?,
    ): OpenSource? {
        val resolved =
            item.resolvedMediaItem
                ?: item.mediaItemResolver?.resolveForCast(item.mediaItem)?.also { item.resolvedMediaItem = it }
                ?: item.mediaItem
        val resolvedUri = resolved.localConfiguration?.uri ?: return null
        val scheme = resolvedUri.scheme?.lowercase(Locale.US)
        if (scheme != "http" && scheme != "https") {
            return openAssetSource(
                ServedAsset(
                    uri = resolvedUri,
                    mimeType = resolved.localConfiguration?.mimeType ?: item.mimeType,
                ),
                rangeHeader,
            )
        }

        val connection =
            (URL(resolvedUri.toString()).openConnection() as HttpURLConnection).apply {
                connectTimeout = REMOTE_CONNECT_TIMEOUT_MS
                readTimeout = REMOTE_READ_TIMEOUT_MS
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Sudoic/3.1 (FOSS Cast)")
                rangeHeader?.let { setRequestProperty(HttpHeaders.Range, it) }
            }
        return runCatching {
            val code = connection.responseCode
            if (code == HTTP_RANGE_NOT_SATISFIABLE) {
                return@runCatching OpenSource.unsatisfiable(null, connection::disconnect)
            }
            if (code >= HttpURLConnection.HTTP_BAD_REQUEST) {
                connection.disconnect()
                return@runCatching null
            }
            val len = connection.getHeaderFieldLong(HttpHeaders.ContentLength, -1L).takeIf { it >= 0L }
            val resolvedMime =
                connection.contentType?.substringBefore(';')?.trim()?.takeIf { it.isNotEmpty() }
                    ?: resolved.localConfiguration?.mimeType
                    ?: item.mimeType
            OpenSource(
                input = connection.inputStream,
                length = len,
                mimeType = normalizeAudioMimeForCast(resolvedMime),
                status = if (code == HttpURLConnection.HTTP_PARTIAL) HttpStatusCode.PartialContent else HttpStatusCode.OK,
                contentRange = connection.getHeaderField(HttpHeaders.ContentRange),
                onClose = connection::disconnect,
            )
        }.getOrElse {
            connection.disconnect()
            Timber.tag("FossCast").w(it, "Remote cast proxy failed")
            null
        }
    }

    private fun contentLength(uri: Uri): Long? =
        runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { fd ->
                fd.statSize.takeIf { it >= 0L }
            }
        }.getOrNull()

    private fun inferMimeType(
        uri: Uri,
        fallback: String,
    ): String =
        runCatching { context.contentResolver.getType(uri) }
            .getOrNull()
            ?.substringBefore(';')
            ?: uri.path
                ?.substringAfterLast('.', "")
                ?.takeIf { it.isNotBlank() }
                ?.lowercase(Locale.US)
                ?.let(MimeTypeMap.getSingleton()::getMimeTypeFromExtension)
            ?: fallback

    private fun normalizeAudioMimeForCast(raw: String): String {
        val lower = raw.lowercase(Locale.US)
        return when {
            lower.contains("flac") -> "audio/flac"
            lower.contains("mpeg") || lower.contains("mp3") -> "audio/mpeg"
            lower.contains("webm") || lower.contains("opus") -> "audio/webm"
            lower.contains("ogg") -> "audio/ogg"
            lower.contains("wav") -> "audio/wav"
            lower.contains("mp4") || lower.contains("aac") || lower.contains("m4a") -> "audio/mp4"
            else -> raw
        }
    }

    private fun extensionForMime(mime: String): String =
        when (mime.lowercase(Locale.US)) {
            "audio/flac" -> "flac"
            "audio/mpeg" -> "mp3"
            "audio/webm" -> "webm"
            "audio/ogg" -> "ogg"
            "audio/wav" -> "wav"
            else -> "m4a"
        }

    private fun parseRange(
        header: String?,
        length: Long?,
    ): ParsedRange? {
        if (header.isNullOrBlank() || !header.startsWith("bytes=")) return null
        val range = header.removePrefix("bytes=").substringBefore(",")
        val startText = range.substringBefore("-")
        val endText = range.substringAfter("-", "")
        val start =
            if (startText.isBlank()) {
                val suffixLength = endText.toLongOrNull()?.takeIf { it > 0L } ?: return null
                val knownLength = length ?: return null
                (knownLength - suffixLength).coerceAtLeast(0L)
            } else {
                max(0L, startText.toLongOrNull() ?: return null)
            }
        val end =
            if (startText.isBlank()) {
                length?.minus(1L)
            } else {
                endText
                    .toLongOrNull()
                    ?.let { reqEnd -> length?.let { min(reqEnd, it - 1L) } ?: reqEnd }
                    ?: length?.minus(1L)
            }
        if (length != null && start >= length) return ParsedRange.Unsatisfiable
        if (end != null && end < start) return ParsedRange.Unsatisfiable
        return ParsedRange.Valid(start, end)
    }

    private fun findLanIpv4Address(): String? =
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

    private fun findFreePort(): Int =
        ServerSocket(0).use { socket ->
            socket.reuseAddress = true
            socket.localPort
        }

    private data class ServedItem(
        val mediaItem: MediaItem,
        val uri: Uri,
        val mimeType: String,
        val mediaItemResolver: CastMediaItemResolver?,
        @Volatile var resolvedMediaItem: MediaItem? = null,
    )

    private data class ServedAsset(
        val uri: Uri,
        val mimeType: String,
    )

    private sealed interface ParsedRange {
        data class Valid(
            val start: Long,
            val end: Long?,
        ) : ParsedRange

        data object Unsatisfiable : ParsedRange
    }

    private data class OpenSource(
        val input: InputStream,
        val length: Long?,
        val mimeType: String,
        val status: HttpStatusCode,
        val contentRange: String?,
        val onClose: () -> Unit = {},
    ) : AutoCloseable {
        override fun close() {
            runCatching { input.close() }
            onClose()
        }

        companion object {
            fun unsatisfiable(
                length: Long?,
                onClose: () -> Unit = {},
            ) = OpenSource(
                input = ByteArrayInputStream(ByteArray(0)),
                length = 0L,
                mimeType = DEFAULT_AUDIO_MIME,
                status = HttpStatusCode.RequestedRangeNotSatisfiable,
                contentRange = length?.let { "bytes */$it" },
                onClose = onClose,
            )
        }
    }

    private class BoundedInputStream(
        private val source: InputStream,
        private var remaining: Long?,
    ) : InputStream() {
        override fun read(): Int {
            val rem = remaining ?: return source.read()
            if (rem <= 0L) return -1
            val v = source.read()
            if (v >= 0) remaining = rem - 1L
            return v
        }

        override fun read(
            buffer: ByteArray,
            offset: Int,
            length: Int,
        ): Int {
            val rem = remaining ?: return source.read(buffer, offset, length)
            if (rem <= 0L) return -1
            val bounded = min(length.toLong(), rem).toInt()
            val n = source.read(buffer, offset, bounded)
            if (n > 0) remaining = rem - n
            return n
        }

        override fun close() = source.close()
    }

    private fun InputStream.skipFully(bytes: Long) {
        var remaining = bytes
        while (remaining > 0L) {
            val skipped = skip(remaining)
            if (skipped <= 0L) {
                if (read() == -1) return
                remaining--
            } else {
                remaining -= skipped
            }
        }
    }
}
