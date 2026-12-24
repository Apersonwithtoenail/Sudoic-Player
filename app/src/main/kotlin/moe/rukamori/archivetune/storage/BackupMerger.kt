/*
 * Sudoic (2026) | Smart Backup Merger for Sudoic / Yuma / InterTune backups
 * Merges songs, artists, albums, playlists, play history, and lyrics without duplicates or corruption.
 * SPDX-License-Identifier: GPL-3.0
 */

package moe.rukamori.archivetune.storage

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.sqlite.db.SupportSQLiteDatabase
import moe.rukamori.archivetune.db.MusicDatabase
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.zip.ZipInputStream

data class BackupMergeSummary(
    val songsAdded: Int,
    val songsMerged: Int,
    val artistsAdded: Int,
    val albumsAdded: Int,
    val playlistsMerged: Int,
    val playlistEntriesAdded: Int,
    val eventsAdded: Int,
    val lyricsAdded: Int,
) {
    fun toReadableMessage(): String =
        buildString {
            append("Merged: +$songsAdded songs")
            if (songsMerged > 0) append(" ($songsMerged updated)")
            if (artistsAdded > 0) append(", +$artistsAdded artists")
            if (albumsAdded > 0) append(", +$albumsAdded albums")
            if (playlistsMerged > 0) append(", $playlistsMerged playlists (+$playlistEntriesAdded tracks)")
            if (eventsAdded > 0) append(", +$eventsAdded history plays")
            if (lyricsAdded > 0) append(", +$lyricsAdded lyrics")
        }
}

object BackupMerger {
    /**
     * Safely merges a Sudoic / Yuma / InterTune `.backup` ZIP (or raw `.db` SQLite file)
     * into the live [targetDatabase] inside a single transaction.
     *
     * - Schema-aware: intersects columns via `PRAGMA table_info` so differing versions never crash.
     * - Deduplicates songs, artists, albums, map rows, playlists (matched by name/browseId/id),
     *   playlist track positions, play-history events `(songId, timestamp)`, and lyrics.
     */
    fun mergeBackupInto(
        context: Context,
        sourceUri: Uri,
        targetDatabase: MusicDatabase,
    ): BackupMergeSummary {
        val tempDir = File(context.cacheDir, "sudoic_merge_${System.currentTimeMillis()}").apply { mkdirs() }
        val tempDb = File(tempDir, "source.db")
        try {
            extractSqliteDatabase(context, sourceUri, tempDb)
            if (!tempDb.exists() || tempDb.length() < 100L) {
                error("Backup file does not contain a readable SQLite database")
            }

            val sourceDb = SQLiteDatabase.openDatabase(tempDb.path, null, SQLiteDatabase.OPEN_READONLY)
            sourceDb.use { src ->
                val target = targetDatabase.openHelper.writableDatabase
                target.beginTransaction()
                try {
                    val summary = performMerge(src, target)
                    target.setTransactionSuccessful()
                    return summary
                } finally {
                    target.endTransaction()
                }
            }
        } finally {
            runCatching { tempDir.deleteRecursively() }
        }
    }

    private fun extractSqliteDatabase(
        context: Context,
        uri: Uri,
        destDb: File,
    ) {
        val rawFile = File(destDb.parentFile, "input.bin")
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(rawFile).use { output -> input.copyTo(output) }
        } ?: error("Could not open selected backup file")

        // Detect ZIP magic bytes ("PK") vs raw SQLite header ("SQLite format 3")
        val header = ByteArray(16)
        rawFile.inputStream().use { it.read(header) }
        val isZip = header[0] == 'P'.code.toByte() && header[1] == 'K'.code.toByte()
        if (!isZip) {
            val isSqlite = header.decodeToString().startsWith("SQLite format 3")
            if (!isSqlite) error("Unsupported backup format (expected .backup ZIP or SQLite .db)")
            rawFile.copyTo(destDb, overwrite = true)
            return
        }

        var foundDb = false
        ZipInputStream(rawFile.inputStream()).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                val name = entry.name.lowercase(Locale.ROOT)
                if (!entry.isDirectory && (name.endsWith("song.db") || name.endsWith(".db")) &&
                    !name.endsWith("-wal") && !name.endsWith("-shm") && !name.endsWith("-journal")
                ) {
                    FileOutputStream(destDb).use { out -> zis.copyTo(out) }
                    foundDb = true
                    break
                }
            }
        }
        if (!foundDb) {
            error("No song.db database found inside the backup archive")
        }
    }

    private fun tableColumns(db: SQLiteDatabase, table: String): Set<String> {
        val cols = LinkedHashSet<String>()
        db.rawQuery("PRAGMA table_info(`$table`)", null).use { c ->
            val nameIdx = c.getColumnIndex("name")
            while (c.moveToNext()) {
                if (nameIdx >= 0) cols.add(c.getString(nameIdx))
            }
        }
        return cols
    }

    private fun targetTableColumns(db: SupportSQLiteDatabase, table: String): Set<String> {
        val cols = LinkedHashSet<String>()
        db.query("PRAGMA table_info(`$table`)").use { c ->
            val nameIdx = c.getColumnIndex("name")
            while (c.moveToNext()) {
                if (nameIdx >= 0) cols.add(c.getString(nameIdx))
            }
        }
        return cols
    }

    private fun copyCommonIgnore(
        src: SQLiteDatabase,
        target: SupportSQLiteDatabase,
        table: String,
    ): Int {
        val srcCols = tableColumns(src, table)
        val dstCols = targetTableColumns(target, table)
        val common = srcCols.intersect(dstCols).toList()
        if (common.isEmpty()) return 0

        val colSql = common.joinToString(", ") { "`$it`" }
        var inserted = 0
        src.rawQuery("SELECT $colSql FROM `$table`", null).use { c ->
            while (c.moveToNext()) {
                val values = ContentValues(common.size)
                common.forEachIndexed { idx, col ->
                    putCursorValue(values, col, c, idx)
                }
                val rowId = target.insert(table, SQLiteDatabase.CONFLICT_IGNORE, values)
                if (rowId != -1L) inserted++
            }
        }
        return inserted
    }

    private fun putCursorValue(
        values: ContentValues,
        col: String,
        cursor: android.database.Cursor,
        idx: Int,
    ) {
        when (cursor.getType(idx)) {
            android.database.Cursor.FIELD_TYPE_NULL -> values.putNull(col)
            android.database.Cursor.FIELD_TYPE_INTEGER -> values.put(col, cursor.getLong(idx))
            android.database.Cursor.FIELD_TYPE_FLOAT -> values.put(col, cursor.getDouble(idx))
            android.database.Cursor.FIELD_TYPE_STRING -> values.put(col, cursor.getString(idx))
            android.database.Cursor.FIELD_TYPE_BLOB -> values.put(col, cursor.getBlob(idx))
        }
    }

    private fun performMerge(
        src: SQLiteDatabase,
        target: SupportSQLiteDatabase,
    ): BackupMergeSummary {
        val artistsAdded = copyCommonIgnore(src, target, "artist")
        val albumsAdded = copyCommonIgnore(src, target, "album")

        // Smart song merge: insert new songs, update existing songs without losing play time or likes.
        val (songsAdded, songsMerged) = mergeSongs(src, target)

        // Relational map tables (CONFLICT_IGNORE guarantees zero duplicates).
        copyCommonIgnore(src, target, "song_artist_map")
        copyCommonIgnore(src, target, "song_album_map")
        copyCommonIgnore(src, target, "album_artist_map")

        // Smart playlist merge: match by browseId, id, or normalized name; append missing songs only.
        val (playlistsMerged, playlistEntriesAdded) = mergePlaylists(src, target)

        // Deduplicate play history by (songId, timestamp).
        val eventsAdded = mergeEvents(src, target)

        // Insert missing lyrics only.
        val lyricsAdded = copyCommonIgnore(src, target, "lyrics")

        return BackupMergeSummary(
            songsAdded = songsAdded,
            songsMerged = songsMerged,
            artistsAdded = artistsAdded,
            albumsAdded = albumsAdded,
            playlistsMerged = playlistsMerged,
            playlistEntriesAdded = playlistEntriesAdded,
            eventsAdded = eventsAdded,
            lyricsAdded = lyricsAdded,
        )
    }

    private fun mergeSongs(
        src: SQLiteDatabase,
        target: SupportSQLiteDatabase,
    ): Pair<Int, Int> {
        val srcCols = tableColumns(src, "song")
        val dstCols = targetTableColumns(target, "song")
        val common = srcCols.intersect(dstCols).toList()
        if (common.isEmpty() || "id" !in common) return 0 to 0

        val existingIds = HashSet<String>()
        val existingPlayTime = HashMap<String, Long>()
        val existingLiked = HashMap<String, Long>()
        target.query("SELECT id, totalPlayTime, liked FROM song").use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0) ?: continue
                existingIds.add(id)
                existingPlayTime[id] = c.getLong(1)
                existingLiked[id] = c.getLong(2)
            }
        }

        val colSql = common.joinToString(", ") { "`$it`" }
        var added = 0
        var updated = 0
        src.rawQuery("SELECT $colSql FROM song", null).use { c ->
            val idIdx = common.indexOf("id")
            val playTimeIdx = common.indexOf("totalPlayTime")
            val likedIdx = common.indexOf("liked")
            while (c.moveToNext()) {
                val id = c.getString(idIdx) ?: continue
                if (id !in existingIds) {
                    val values = ContentValues(common.size)
                    common.forEachIndexed { idx, col -> putCursorValue(values, col, c, idx) }
                    if (target.insert("song", SQLiteDatabase.CONFLICT_IGNORE, values) != -1L) {
                        added++
                        existingIds.add(id)
                    }
                } else {
                    val curPlay = existingPlayTime[id] ?: 0L
                    val srcPlay = if (playTimeIdx >= 0 && !c.isNull(playTimeIdx)) c.getLong(playTimeIdx) else 0L
                    val curLike = existingLiked[id] ?: 0L
                    val srcLike = if (likedIdx >= 0 && !c.isNull(likedIdx)) c.getLong(likedIdx) else 0L
                    val bestPlay = maxOf(curPlay, srcPlay)
                    val bestLike = if (curLike != 0L || srcLike != 0L) 1L else 0L
                    if (bestPlay > curPlay || bestLike > curLike) {
                        val patch = ContentValues()
                        if (bestPlay > curPlay) patch.put("totalPlayTime", bestPlay)
                        if (bestLike > curLike) patch.put("liked", bestLike)
                        target.update("song", SQLiteDatabase.CONFLICT_IGNORE, patch, "id = ?", arrayOf(id))
                        updated++
                    }
                }
            }
        }
        return added to updated
    }

    private fun mergePlaylists(
        src: SQLiteDatabase,
        target: SupportSQLiteDatabase,
    ): Pair<Int, Int> {
        val srcPlCols = tableColumns(src, "playlist")
        val dstPlCols = targetTableColumns(target, "playlist")
        val commonPl = srcPlCols.intersect(dstPlCols).toList()
        if ("id" !in commonPl || "name" !in commonPl) return 0 to 0

        val idByKey = HashMap<String, String>()
        val existingIds = HashSet<String>()
        target.query("SELECT id, name, browseId FROM playlist").use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0) ?: continue
                val name = c.getString(1)?.trim()?.lowercase(Locale.ROOT).orEmpty()
                val browseId = if (!c.isNull(2)) c.getString(2)?.trim().orEmpty() else ""
                existingIds.add(id)
                if (browseId.isNotEmpty()) idByKey["browse:$browseId"] = id
                if (name.isNotEmpty()) idByKey["name:$name"] = id
            }
        }

        val idMap = HashMap<String, String>()
        val plSql = commonPl.joinToString(", ") { "`$it`" }
        var playlistsTouched = 0
        src.rawQuery("SELECT $plSql FROM playlist", null).use { c ->
            val idIdx = commonPl.indexOf("id")
            val nameIdx = commonPl.indexOf("name")
            val browseIdx = commonPl.indexOf("browseId")
            while (c.moveToNext()) {
                val srcId = c.getString(idIdx) ?: continue
                val name = c.getString(nameIdx)?.trim()?.lowercase(Locale.ROOT).orEmpty()
                val browseId = if (browseIdx >= 0 && !c.isNull(browseIdx)) c.getString(browseIdx)?.trim().orEmpty() else ""
                val matchedId =
                    (if (browseId.isNotEmpty()) idByKey["browse:$browseId"] else null)
                        ?: (if (srcId in existingIds) srcId else null)
                        ?: (if (name.isNotEmpty()) idByKey["name:$name"] else null)

                if (matchedId != null) {
                    idMap[srcId] = matchedId
                } else {
                    val values = ContentValues(commonPl.size)
                    commonPl.forEachIndexed { idx, col -> putCursorValue(values, col, c, idx) }
                    if (target.insert("playlist", SQLiteDatabase.CONFLICT_IGNORE, values) != -1L) {
                        idMap[srcId] = srcId
                        existingIds.add(srcId)
                        if (browseId.isNotEmpty()) idByKey["browse:$browseId"] = srcId
                        if (name.isNotEmpty()) idByKey["name:$name"] = srcId
                        playlistsTouched++
                    }
                }
            }
        }

        // Merge playlist_song_map without duplicating tracks or colliding positions.
        val srcMapCols = tableColumns(src, "playlist_song_map")
        val dstMapCols = targetTableColumns(target, "playlist_song_map")
        if ("playlistId" !in srcMapCols || "songId" !in srcMapCols ||
            "playlistId" !in dstMapCols || "songId" !in dstMapCols
        ) {
            return playlistsTouched to 0
        }

        val existingSongsByPl = HashMap<String, MutableSet<String>>()
        val nextPosByPl = HashMap<String, Int>()
        target.query("SELECT playlistId, songId, position FROM playlist_song_map").use { c ->
            while (c.moveToNext()) {
                val plId = c.getString(0) ?: continue
                val songId = c.getString(1) ?: continue
                val pos = c.getInt(2)
                existingSongsByPl.getOrPut(plId) { HashSet() }.add(songId)
                val curMax = nextPosByPl[plId] ?: -1
                if (pos > curMax) nextPosByPl[plId] = pos
            }
        }

        val hasSetVideoId = "setVideoId" in srcMapCols && "setVideoId" in dstMapCols
        val mapSql = if (hasSetVideoId) "playlistId, songId, setVideoId" else "playlistId, songId"
        val orderSql = if ("position" in srcMapCols) " ORDER BY playlistId, position" else ""
        val touchedPlIds = HashSet<String>()
        var entriesAdded = 0

        src.rawQuery("SELECT $mapSql FROM playlist_song_map$orderSql", null).use { c ->
            while (c.moveToNext()) {
                val srcPlId = c.getString(0) ?: continue
                val songId = c.getString(1) ?: continue
                val targetPlId = idMap[srcPlId] ?: continue
                val seen = existingSongsByPl.getOrPut(targetPlId) { HashSet() }
                if (!seen.add(songId)) continue

                val pos = (nextPosByPl[targetPlId] ?: -1) + 1
                nextPosByPl[targetPlId] = pos
                val values = ContentValues().apply {
                    put("playlistId", targetPlId)
                    put("songId", songId)
                    put("position", pos)
                    if (hasSetVideoId && !c.isNull(2)) {
                        put("setVideoId", c.getString(2))
                    }
                }
                if (target.insert("playlist_song_map", SQLiteDatabase.CONFLICT_IGNORE, values) != -1L) {
                    entriesAdded++
                    touchedPlIds.add(targetPlId)
                }
            }
        }

        return maxOf(playlistsTouched, touchedPlIds.size) to entriesAdded
    }

    private fun mergeEvents(
        src: SQLiteDatabase,
        target: SupportSQLiteDatabase,
    ): Int {
        val srcCols = tableColumns(src, "event")
        val dstCols = targetTableColumns(target, "event")
        if ("songId" !in srcCols || "timestamp" !in srcCols ||
            "songId" !in dstCols || "timestamp" !in dstCols
        ) {
            return 0
        }

        val existing = HashSet<String>()
        target.query("SELECT songId, timestamp FROM event").use { c ->
            while (c.moveToNext()) {
                val sid = c.getString(0) ?: continue
                existing.add("$sid|${c.getLong(1)}")
            }
        }

        val hasPlayTime = "playTime" in srcCols && "playTime" in dstCols
        val sql = if (hasPlayTime) "SELECT songId, timestamp, playTime FROM event" else "SELECT songId, timestamp FROM event"
        var added = 0
        src.rawQuery(sql, null).use { c ->
            while (c.moveToNext()) {
                val sid = c.getString(0) ?: continue
                val ts = c.getLong(1)
                val key = "$sid|$ts"
                if (!existing.add(key)) continue
                val values = ContentValues().apply {
                    put("songId", sid)
                    put("timestamp", ts)
                    if (hasPlayTime && !c.isNull(2)) put("playTime", c.getLong(2))
                }
                if (target.insert("event", SQLiteDatabase.CONFLICT_IGNORE, values) != -1L) {
                    added++
                }
            }
        }
        return added
    }
}
