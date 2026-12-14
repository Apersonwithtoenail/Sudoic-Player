/*
 * Sudoic (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.localmedia

import android.content.ContentUris
import android.content.Context
import android.os.Build
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * Lightweight in-memory index mapping each local song's MediaStore content URI to its
 * human-readable relative folder path (e.g. "Music/Sudoic/Artist"), powering the
 * InterTune-style Folder Browser without requiring any Room schema migration.
 */
object LocalFolderIndex {
    private val _folderBySongId = MutableStateFlow<Map<String, String>>(emptyMap())
    val folderBySongId: StateFlow<Map<String, String>> = _folderBySongId.asStateFlow()

    fun updateAll(entries: Map<String, String>) {
        _folderBySongId.value = entries
    }

    @Suppress("DEPRECATION")
    suspend fun ensureLoaded(context: Context) {
        if (_folderBySongId.value.isNotEmpty()) return
        withContext(Dispatchers.IO) {
            val map = linkedMapOf<String, String>()
            val projection =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    arrayOf(MediaStore.Audio.Media._ID, MediaStore.MediaColumns.RELATIVE_PATH)
                } else {
                    arrayOf(MediaStore.Audio.Media._ID, MediaStore.MediaColumns.DATA)
                }
            runCatching {
                context.contentResolver
                    .query(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                        projection,
                        "${MediaStore.Audio.Media.SIZE} > 0",
                        null,
                        null,
                    )?.use { cursor ->
                        val idIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                        val relIdx = cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                        val dataIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
                        while (cursor.moveToNext()) {
                            val uri =
                                ContentUris
                                    .withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, cursor.getLong(idIdx))
                                    .toString()
                            val rawPath =
                                if (relIdx >= 0 && !cursor.isNull(relIdx)) {
                                    cursor.getString(relIdx)
                                } else if (dataIdx >= 0 && !cursor.isNull(dataIdx)) {
                                    cursor.getString(dataIdx)?.replace('\\', '/')?.substringBeforeLast('/', "")
                                } else {
                                    null
                                }
                            val cleanFolder =
                                LocalSongScanConfig
                                    .normalizeFolderEntry(rawPath.orEmpty())
                                    .ifBlank { "Root" }
                            map[uri] = cleanFolder
                        }
                    }
            }
            if (map.isNotEmpty()) {
                _folderBySongId.value = map
            }
        }
    }
}
