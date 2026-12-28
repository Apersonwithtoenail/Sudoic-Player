/*
 * Sudoic (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.download

import moe.rukamori.archivetune.playback.ExoDownloadService

import moe.rukamori.archivetune.playback.MusicService

import android.content.Context
import android.content.ContentValues
import android.net.ConnectivityManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import timber.log.Timber
import androidx.media3.datasource.DataSourceInputStream
import androidx.core.content.getSystemService
import androidx.core.net.toUri
import androidx.media3.database.DatabaseProvider
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSink
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadNotificationHelper
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.constants.AudioQuality
import moe.rukamori.archivetune.constants.DownloadOnWifiOnlyKey
import moe.rukamori.archivetune.constants.FlacOnlyModeKey
import moe.rukamori.archivetune.constants.PreventFakeLosslessExportKey
import moe.rukamori.archivetune.constants.SudoicAutoTagExportsKey
import moe.rukamori.archivetune.constants.SudoicDownloadFormat
import moe.rukamori.archivetune.constants.SudoicDownloadFormatKey
import moe.rukamori.archivetune.db.entities.LyricsEntity
import moe.rukamori.archivetune.constants.AudioQualityKey
import moe.rukamori.archivetune.constants.PlaybackSource
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.db.entities.FormatEntity
import moe.rukamori.archivetune.db.entities.SongEntity
import moe.rukamori.archivetune.di.DownloadCache
import moe.rukamori.archivetune.di.PlayerCache
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.extensions.toEnum
import kotlinx.coroutines.flow.first
import moe.rukamori.archivetune.innertube.YouTube
import moe.rukamori.archivetune.playback.resolvers.formatIdForSource
import moe.rukamori.archivetune.utils.AuthScopedCacheValue
import moe.rukamori.archivetune.utils.ProxyAuth
import moe.rukamori.archivetune.utils.StreamClientUtils
import moe.rukamori.archivetune.utils.YTPlayerUtils
import moe.rukamori.archivetune.utils.dataStore
import moe.rukamori.archivetune.utils.getAsync
import moe.rukamori.archivetune.utils.isLowDataModeActive
import moe.rukamori.archivetune.utils.retryWithoutPlaybackLoginContext
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import java.io.IOException
import java.time.LocalDateTime
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DownloadUtil
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        val database: MusicDatabase,
        val databaseProvider: DatabaseProvider,
        @DownloadCache val downloadCache: Cache,
        @PlayerCache val playerCache: Cache,
    ) {
        private val connectivityManager = context.getSystemService<ConnectivityManager>()!!
        private val downloadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val songUrlCache = ConcurrentHashMap<String, AuthScopedCacheValue>()
        private val downloadExecutor = Executors.newFixedThreadPool(DEFAULT_MAX_PARALLEL_DOWNLOADS)

        private val mediaOkHttpClient: OkHttpClient by lazy {
            OkHttpClient
                .Builder()
                .proxy(YouTube.streamOkHttpProxy)
                .proxyAuthenticator(ProxyAuth.proxyAuthenticator)
                .followRedirects(true)
                .followSslRedirects(true)
                .retryOnConnectionFailure(true)
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .dispatcher(
                    okhttp3.Dispatcher().apply {
                        maxRequests = MAX_DOWNLOAD_HTTP_REQUESTS
                        maxRequestsPerHost = DEFAULT_MAX_PARALLEL_DOWNLOADS
                    },
                ).connectionPool(
                    ConnectionPool(
                        MAX_IDLE_DOWNLOAD_CONNECTIONS,
                        DOWNLOAD_CONNECTION_KEEP_ALIVE_MINUTES,
                        TimeUnit.MINUTES,
                    ),
                ).addInterceptor { chain ->
                    val request = chain.request()
                    val host = request.url.host
                    val isYouTubeMediaHost =
                        host.endsWith("googlevideo.com") ||
                            host.endsWith("googleusercontent.com") ||
                            host.endsWith("youtube.com") ||
                            host.endsWith("youtube-nocookie.com") ||
                            host.endsWith("ytimg.com")

                    if (!isYouTubeMediaHost) return@addInterceptor chain.proceed(request)

                    val requestProfile = StreamClientUtils.resolveRequestProfile(request.url)
                    chain.proceed(
                        StreamClientUtils
                            .applyRequestProfile(
                                request.newBuilder(),
                                requestProfile,
                            ).build(),
                    )
                }.build()
        }

        val downloads = MutableStateFlow<Map<String, Download>>(emptyMap())

        private suspend fun resolveDownloadAudioQuality(lowDataModeActive: Boolean): AudioQuality =
            if (lowDataModeActive) {
                AudioQuality.LOW
            } else {
                context.dataStore.getAsync(AudioQualityKey, AudioQuality.AUTO.name).toEnum(AudioQuality.AUTO)
            }

        private suspend fun resolveDownloadDataSpec(dataSpec: DataSpec): DataSpec {
            val mediaId = dataSpec.key ?: error("No media id")
            val length = if (dataSpec.length >= 0) dataSpec.length else 1
            if (playerCache.isCached(mediaId, dataSpec.position, length)) {
                return dataSpec
            }
            val lowDataModeActive = context.isLowDataModeActive()
            val requestedAudioQuality = resolveDownloadAudioQuality(lowDataModeActive)
            val streamCacheKey = buildSongUrlCacheKey(mediaId, requestedAudioQuality)
            val authFingerprint = YouTube.currentPlaybackAuthState().fingerprint
            songUrlCache[streamCacheKey]
                ?.takeIf {
                    it.isValidFor(
                        authFingerprint = authFingerprint,
                        minimumRemainingMs = YTPlayerUtils.STREAM_URL_EXPIRY_SAFETY_MS,
                    )
                }?.let {
                    return dataSpec.withUri(it.url.toUri())
                }
            val playbackData =
                withContext(Dispatchers.IO) {
                    context.retryWithoutPlaybackLoginContext {
                        YTPlayerUtils.playerResponseForDownload(
                            mediaId,
                            audioQuality = requestedAudioQuality,
                            connectivityManager = connectivityManager,
                            networkMetered = lowDataModeActive,
                        )
                    }
                }.getOrThrow()
            persistPlaybackMetadata(mediaId, playbackData)

            val streamUrl = playbackData.streamUrl

            songUrlCache[streamCacheKey] =
                AuthScopedCacheValue(
                    url = streamUrl,
                    expiresAtMs = System.currentTimeMillis() + (playbackData.streamExpiresInSeconds * 1000L),
                    authFingerprint = playbackData.authFingerprint,
                )
            return dataSpec.withUri(streamUrl.toUri())
        }

        private val dataSourceFactory =
            ResolvingDataSource.Factory(
                CacheDataSource
                    .Factory()
                    .setCache(playerCache)
                    .setUpstreamDataSourceFactory(
                        OkHttpDataSource.Factory(
                            mediaOkHttpClient,
                        ),
                    ).setCacheWriteDataSinkFactory(
                        CacheDataSink.Factory().setCache(playerCache).setBufferSize(DOWNLOAD_WRITE_BUFFER_SIZE),
                    ),
            ) { dataSpec ->
                val future = CompletableFuture<DataSpec>()
                downloadScope.launch(Dispatchers.IO) {
                    try {
                        future.complete(resolveDownloadDataSpec(dataSpec))
                    } catch (e: Throwable) {
                        future.completeExceptionally(e)
                    }
                }
                try {
                    future.get()
                } catch (e: ExecutionException) {
                    val cause = e.cause ?: e
                    if (cause is IOException) throw cause
                    if (cause is RuntimeException) throw cause
                    throw IOException(cause)
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw IOException("Interrupted resolving download stream", e)
                }
            }

        val downloadNotificationHelper =
            DownloadNotificationHelper(context, ExoDownloadService.CHANNEL_ID)

        val downloadManager: DownloadManager =
            DownloadManager(
                context,
                databaseProvider,
                downloadCache,
                dataSourceFactory,
                downloadExecutor,
            ).apply {
                maxParallelDownloads = DEFAULT_MAX_PARALLEL_DOWNLOADS
                addListener(
                    object : DownloadManager.Listener {
                        override fun onDownloadChanged(
                            downloadManager: DownloadManager,
                            download: Download,
                            finalException: Exception?,
                        ) {
                            downloads.update { map ->
                                map.toMutableMap().apply {
                                    set(download.request.id, download)
                                }
                            }
                            if (download.state == Download.STATE_COMPLETED) {
                                val isComplete =
                                    download.bytesDownloaded > 0L &&
                                        (download.contentLength <= 0L || download.bytesDownloaded >= download.contentLength)
                                if (isComplete) {
                                    exportCachedSongToMediaStore(download.request.id)
                                } else {
                                    Timber.w(
                                        "Skipping export for %s: incomplete download (%d / %d bytes)",
                                        download.request.id,
                                        download.bytesDownloaded,
                                        download.contentLength,
                                    )
                                }
                            } else if (download.state == Download.STATE_FAILED) {
                                val message = finalException?.message.orEmpty()
                                val isStorageFull =
                                    message.contains("ENOSPC", ignoreCase = true) ||
                                        message.contains("No space left", ignoreCase = true) ||
                                        message.contains("storage full", ignoreCase = true)
                                if (isStorageFull) {
                                    Timber.w(finalException, "Download paused/failed: storage full for %s", download.request.id)
                                    runCatching { downloadManager.pauseDownloads() }
                                } else {
                                    Timber.w(finalException, "Download failed for %s", download.request.id)
                                }
                            }
                        }
                    },
                )
            }

        init {
            downloadScope.launch {
                val result = mutableMapOf<String, Download>()
                runCatching {
                    val cursor = downloadManager.downloadIndex.getDownloads()
                    try {
                        while (cursor.moveToNext()) {
                            runCatching {
                                result[cursor.download.request.id] = cursor.download
                            }.onFailure { err ->
                                Timber.w(err, "Skipping unreadable download index entry")
                            }
                        }
                    } finally {
                        runCatching { cursor.close() }
                    }
                }.onFailure { err ->
                    Timber.w(err, "Failed reading download index")
                }
                downloads.value = result
            }
            downloadScope.launch {
                context.dataStore.data
                    .map { it[DownloadOnWifiOnlyKey] ?: false }
                    .distinctUntilChanged()
                    .collect { wifiOnly ->
                        val cm = context.getSystemService<ConnectivityManager>()
                        val isWifi = cm?.activeNetwork?.let { net ->
                            cm.getNetworkCapabilities(net)?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)
                        } ?: true
                        if (wifiOnly && !isWifi) {
                            downloadManager.pauseDownloads()
                        } else {
                            downloadManager.resumeDownloads()
                        }
                    }
            }
            downloadScope.launch {
                var previousFingerprint: String? = null
                YouTube.authStateFlow
                    .map { it.fingerprint }
                    .distinctUntilChanged()
                    .collect { fingerprint ->
                        if (previousFingerprint != null && previousFingerprint != fingerprint) {
                            songUrlCache.clear()
                        }
                        previousFingerprint = fingerprint
                    }
            }
        }

        fun getDownload(songId: String): Flow<Download?> = downloads.map { it[songId] }

        fun getOfflineSongIds(): Set<String> {
            val ids = mutableSetOf<String>()
            downloads.value.forEach { (id, download) ->
                if (download.state == Download.STATE_COMPLETED) {
                    ids.add(id)
                }
            }
            runCatching { ids.addAll(downloadCache.keys) }
            runCatching { ids.addAll(playerCache.keys) }
            return ids
        }

        private fun hasSufficientExportStorage(minBytes: Long = MIN_EXPORT_FREE_BYTES): Boolean =
            runCatching {
                val targetDir =
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
                        ?: context.filesDir
                val statFs = StatFs(targetDir.path)
                statFs.availableBytes >= minBytes
            }.getOrDefault(true)

        private fun buildSongUrlCacheKey(
            mediaId: String,
            requestedAudioQuality: AudioQuality,
        ): String = "$mediaId:${requestedAudioQuality.name}"

        private fun exportCachedSongToMediaStore(mediaId: String) {
            downloadScope.launch {
                runCatching {
                    if (!hasSufficientExportStorage()) {
                        Timber.w("Skipping export for %s: critically low storage", mediaId)
                        return@runCatching
                    }
                    val songWithArtists = database.getSongByIdBlocking(mediaId) ?: return@runCatching
                    val title = songWithArtists.song.title.ifBlank { mediaId }
                    val artist = songWithArtists.artists.joinToString(", ") { it.name }.ifBlank { "Unknown Artist" }
                    val album = songWithArtists.song.albumName.orEmpty().ifBlank { "Singles" }
                    val prefs = context.dataStore.data.first()
                    val formatName = prefs[SudoicDownloadFormatKey]
                    val desiredFormat = SudoicDownloadFormat.entries.firstOrNull { it.name == formatName }
                        ?: SudoicDownloadFormat.ORIGINAL
                    val preventFakeLossless = prefs[PreventFakeLosslessExportKey] ?: true
                    val flacOnlyMode = prefs[FlacOnlyModeKey] ?: false
                    val autoTagExports = prefs[SudoicAutoTagExportsKey] ?: true
                    if (flacOnlyMode) {
                        val fmt = runCatching { database.format(mediaId).first() }.getOrNull()
                        val mime = fmt?.mimeType.orEmpty().lowercase()
                        val isLosslessSource = mime.contains("flac") || mime.contains("wav") || mime.contains("alac")
                        if (!isLosslessSource) {
                            Timber.i("Skipping export for %s: FLAC-only mode active (source=%s)", mediaId, mime.ifBlank { "unknown" })
                            return@runCatching
                        }
                    }
                    val cachedLyrics =
                        if (autoTagExports) {
                            runCatching { database.lyrics(mediaId).first()?.lyrics }
                                .getOrNull()
                                ?.takeIf { it.isNotBlank() && it != LyricsEntity.LYRICS_NOT_FOUND }
                        } else {
                            null
                        }
                    SudoicAudioExporter.exportFromCache(
                        context = context,
                        downloadCache = downloadCache,
                        mediaId = mediaId,
                        title = title,
                        artist = artist,
                        album = album,
                        desiredFormat = desiredFormat,
                        preventFakeLossless = preventFakeLossless || flacOnlyMode,
                        artworkUrl = songWithArtists.song.thumbnailUrl,
                        lyrics = cachedLyrics,
                        embedCoverAndLyrics = autoTagExports,
                    )
                }
            }
        }

        private fun persistPlaybackMetadata(
            mediaId: String,
            playbackData: YTPlayerUtils.PlaybackData,
        ) {
            downloadScope.launch {
                runCatching {
                    val format = playbackData.format
                    val contentLength = format.contentLength ?: 0L
                    val resolvedCodecs =
                        format.mimeType
                            .substringAfter("codecs=", "")
                            .removeSurrounding("\"")
                            .substringBefore("\"")

                    database.query {
                        upsert(
                            FormatEntity(
                                id = formatIdForSource(mediaId, PlaybackSource.YT_MUSIC),
                                itag = format.itag,
                                mimeType = format.mimeType.split(";")[0],
                                codecs = resolvedCodecs,
                                bitrate = format.bitrate,
                                sampleRate = format.audioSampleRate,
                                contentLength = contentLength,
                                loudnessDb = playbackData.audioConfig?.loudnessDb,
                                perceptualLoudnessDb = playbackData.audioConfig?.perceptualLoudnessDb,
                                playbackUrl = playbackData.playbackTracking?.videostatsPlaybackUrl?.baseUrl,
                            ),
                        )

                        val now = LocalDateTime.now()
                        val existing = getSongByIdBlocking(mediaId)?.song

                        val updatedSong =
                            if (existing != null) {
                                if (existing.dateDownload == null) existing.copy(dateDownload = now) else existing
                            } else {
                                SongEntity(
                                    id = mediaId,
                                    title = playbackData.videoDetails?.title ?: context.getString(R.string.unknown),
                                    duration = playbackData.videoDetails?.lengthSeconds?.toIntOrNull() ?: 0,
                                    thumbnailUrl =
                                        playbackData.videoDetails
                                            ?.thumbnail
                                            ?.thumbnails
                                            ?.lastOrNull()
                                            ?.url,
                                    dateDownload = now,
                                )
                            }

                        upsert(updatedSong)
                    }
                }
            }
        }

        companion object {
            private const val DEFAULT_MAX_PARALLEL_DOWNLOADS = 6
            private const val MAX_IDLE_DOWNLOAD_CONNECTIONS = 12
            private const val MAX_DOWNLOAD_HTTP_REQUESTS = 24
            private const val DOWNLOAD_CONNECTION_KEEP_ALIVE_MINUTES = 5L
            private const val DOWNLOAD_WRITE_BUFFER_SIZE = 256 * 1024
            private const val MIN_EXPORT_FREE_BYTES = 16L * 1024L * 1024L
        }
    }
