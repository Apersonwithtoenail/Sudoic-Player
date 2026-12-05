package moe.rukamori.archivetune.download

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentValues
import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.DownloadLocationUriKey
import moe.rukamori.archivetune.constants.FlacDownloadQualityKey
import moe.rukamori.archivetune.constants.FlacQuality
import moe.rukamori.archivetune.db.entities.ArtistEntity
import moe.rukamori.archivetune.db.entities.Song
import moe.rukamori.archivetune.db.entities.SongEntity
import moe.rukamori.archivetune.extensions.toEnum
import moe.rukamori.archivetune.utils.dataStore
import moe.rukamori.archivetune.utils.getAsync
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDateTime
import java.util.Locale

class FlacDownloadWorker(
    private val context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    private val safDirectoryManager = SafDirectoryManager(context)
    private val notificationManager by lazy { NotificationManagerCompat.from(context) }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val songId = inputData.getString("songId") ?: return@withContext Result.failure()
        val title = inputData.getString("title") ?: return@withContext Result.failure()
        val artist = inputData.getString("artist") ?: return@withContext Result.failure()
        val album = inputData.getString("album") ?: return@withContext Result.failure()

        createNotificationChannel()
        setForeground(createForegroundInfo(title, 0, ""))

        val treeUriString = context.dataStore.getAsync(DownloadLocationUriKey, "")
        val entryPoint =
            EntryPointAccessors.fromApplication(context.applicationContext, FlacDownloaderEntryPoint::class.java)

        val song =
            entryPoint.database().song(songId).first()
                ?: Song(
                    song = SongEntity(id = songId, title = title, albumName = album),
                    artists = listOf(ArtistEntity(id = artist, name = artist)),
                )

        val quality =
            context.dataStore.getAsync(FlacDownloadQualityKey, FlacQuality.HI_RES.name).toEnum(FlacQuality.HI_RES)

        val streamUrl = entryPoint.losslessStreamResolver().resolve(song, quality)
        if (streamUrl == null) {
            showDownloadError(title)
            return@withContext Result.failure()
        }

        val safeArtist = sanitizeFileName(artist.ifBlank { "Unknown Artist" })
        val safeAlbum = sanitizeFileName(album.ifBlank { "Singles" })
        val fileName = "${sanitizeFileName(title)}.flac"
        var outputStream: OutputStream? = null
        var deleteFile: () -> Unit = {}
        var finalizeFile: () -> Unit = {}
        var savedPath = "Music/Sudoic/$safeArtist/$safeAlbum/$fileName"

        if (treeUriString.isNotEmpty()) {
            val treeUri = Uri.parse(treeUriString)
            val albumDir = safDirectoryManager.getOrCreateAlbumDirectory(treeUri, artist, album)
                ?: return@withContext Result.failure()

            val existingFile = albumDir.findFile(fileName)
            if (existingFile != null && existingFile.exists()) {
                entryPoint.database().update(song.song.copy(dateDownload = LocalDateTime.now()))
                return@withContext Result.success()
            }

            val file = albumDir.createFile("audio/flac", fileName) ?: return@withContext Result.failure()
            deleteFile = { file.delete() }
            outputStream = context.contentResolver.openOutputStream(file.uri)
            savedPath = file.uri.path ?: fileName
        } else {
            val resolver = context.contentResolver
            val relPath = "${Environment.DIRECTORY_MUSIC}/Sudoic/$safeArtist/$safeAlbum"
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, "audio/flac")
                put(MediaStore.Audio.Media.ARTIST, artist)
                put(MediaStore.Audio.Media.ALBUM, album)
                put(MediaStore.Audio.Media.TITLE, title)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
            }
            val uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                ?: return@withContext Result.failure()
            deleteFile = { resolver.delete(uri, null, null) }
            finalizeFile = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                    resolver.update(uri, done, null, null)
                }
            }
            outputStream = resolver.openOutputStream(uri)
        }

        if (outputStream == null) {
            return@withContext Result.failure()
        }

        var connection: HttpURLConnection? = null
        var inputStream: InputStream? = null
        try {
            val url = URL(streamUrl.url)
            connection = (url.openConnection() as HttpURLConnection).apply {
                setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36")
                setRequestProperty("Referer", "https://music.youtube.com/")
                connectTimeout = 10_000
                readTimeout = 30_000
                connect()
            }

            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                deleteFile()
                return@withContext Result.failure()
            }

            val totalBytes = connection.contentLengthLong
            inputStream = connection.inputStream
            val buffer = ByteArray(65_536)
            var downloadedBytes = 0L
            var lastTickTime = SystemClock.elapsedRealtime()
            var lastTickBytes = 0L
            var lastNotifyTime = 0L

            outputStream.use { out ->
                while (true) {
                    val read = inputStream.read(buffer)
                    if (read == -1) break
                    out.write(buffer, 0, read)
                    downloadedBytes += read

                    val now = SystemClock.elapsedRealtime()
                    val elapsedMs = now - lastTickTime
                    if (elapsedMs >= 400L) {
                        val bytesPerSec = ((downloadedBytes - lastTickBytes) * 1000L) / elapsedMs.coerceAtLeast(1L)
                        val speedLabel = formatSpeed(bytesPerSec)
                        val pct = if (totalBytes > 0L) ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100) else 0
                        setProgress(
                            workDataOf(
                                "progress" to pct,
                                "speed" to speedLabel,
                                "downloadedBytes" to downloadedBytes,
                                "totalBytes" to totalBytes,
                            )
                        )
                        if (now - lastNotifyTime >= 900L) {
                            notificationManager.notify(title.hashCode(), buildNotification(title, pct, speedLabel))
                            lastNotifyTime = now
                        }
                        lastTickTime = now
                        lastTickBytes = downloadedBytes
                    }
                }
                out.flush()
            }

            finalizeFile()
            entryPoint.database().update(song.song.copy(dateDownload = LocalDateTime.now()))
            withContext(Dispatchers.Main) {
                Toast.makeText(context, context.getString(R.string.flac_download_saved, savedPath), Toast.LENGTH_SHORT).show()
            }
            Result.success()
        } catch (e: Exception) {
            deleteFile()
            showDownloadError(title)
            Result.failure()
        } finally {
            inputStream?.close()
            connection?.disconnect()
            safDirectoryManager.clearCache()
        }
    }

    private fun formatSpeed(bytesPerSec: Long): String =
        when {
            bytesPerSec >= 1_048_576L -> String.format(Locale.US, "%.1f MB/s", bytesPerSec / 1_048_576.0)
            bytesPerSec >= 1_024L -> String.format(Locale.US, "%.0f KB/s", bytesPerSec / 1_024.0)
            else -> "$bytesPerSec B/s"
        }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(
                NotificationChannel(
                    "download",
                    context.getString(R.string.downloading),
                    NotificationManager.IMPORTANCE_LOW,
                ),
            )
        }
    }

    private fun showDownloadError(title: String) {
        createNotificationChannel()
        val notification =
            NotificationCompat.Builder(context, "download")
                .setContentTitle(context.getString(R.string.flac_download_failed))
                .setContentText(title)
                .setSmallIcon(R.drawable.error)
                .build()
        notificationManager.notify(title.hashCode(), notification)
    }

    private fun buildNotification(title: String, progress: Int, speed: String) =
        NotificationCompat.Builder(context, "download")
            .setContentTitle(if (speed.isNotBlank()) "$title • $speed" else title)
            .setContentText(if (progress > 0) "$progress%" else context.getString(R.string.downloading))
            .setSmallIcon(R.drawable.download)
            .setProgress(100, progress, progress == 0)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .build()

    private fun createForegroundInfo(title: String, progress: Int, speed: String): ForegroundInfo {
        val notification = buildNotification(title, progress, speed)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                title.hashCode(),
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(title.hashCode(), notification)
        }
    }
}
