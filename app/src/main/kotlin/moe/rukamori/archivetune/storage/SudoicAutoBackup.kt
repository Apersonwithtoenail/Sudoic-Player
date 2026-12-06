/*
 * Sudoic (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.storage

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.core.net.toUri
import androidx.datastore.preferences.core.edit
import androidx.documentfile.provider.DocumentFile
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.constants.AutoBackupEnabledKey
import moe.rukamori.archivetune.constants.AutoBackupFolderKey
import moe.rukamori.archivetune.constants.AutoBackupIntervalHoursKey
import moe.rukamori.archivetune.constants.AutoBackupKeepKey
import moe.rukamori.archivetune.constants.AutoBackupLastFolderKey
import moe.rukamori.archivetune.constants.AutoBackupLastResultKey
import moe.rukamori.archivetune.constants.AutoBackupLastRunKey
import moe.rukamori.archivetune.db.InternalDatabase
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.extensions.div
import moe.rukamori.archivetune.extensions.zipOutputStream
import moe.rukamori.archivetune.utils.dataStore
import java.io.File
import java.io.FileInputStream
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry

object SudoicAutoBackupPolicy {
    private val stamp: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMddHHmmss")
    private const val PARTIAL = ".partial"

    private fun pattern(appName: String): Regex =
        Regex("^" + Regex.escape(appName) + """_(\d+)_(\d{14})(?: \((\d+)\))?\.backup$""")

    fun fileName(appName: String, dbVersion: Int, time: LocalDateTime): String =
        "${appName}_${dbVersion}_${time.format(stamp)}.backup"

    fun partialName(name: String): String = "$name$PARTIAL"

    fun toDelete(appName: String, names: List<String>, keep: Int): List<String> {
        val kept = keep.coerceAtLeast(1)
        val ours = pattern(appName)
        val backups = names.mapNotNull { name ->
            ours.matchEntire(name)?.let { match ->
                val copy = match.groupValues[3]
                BackupEntry(name, match.groupValues[2], if (copy.isEmpty()) 0 else copy.toIntOrNull() ?: Int.MAX_VALUE)
            }
        }
        if (backups.size <= kept) return emptyList()
        return backups
            .sortedWith(compareBy<BackupEntry>({ it.stamp }, { it.copy }))
            .take(backups.size - kept)
            .map { it.name }
    }

    private data class BackupEntry(val name: String, val stamp: String, val copy: Int)
}

object SudoicAutoBackup {
    const val UNIQUE_PERIODIC_WORK = "sudoic_auto_backup_periodic"
    const val UNIQUE_NOW_WORK = "sudoic_auto_backup_now"
    const val INPUT_MANUAL = "manual"
    const val INPUT_INTERVAL_HOURS = "interval_hours"
    const val INPUT_REQUESTED_AT = "requested_at"
    const val DEFAULT_INTERVAL_HOURS = 24
    const val DEFAULT_KEEP = 5
    private const val APP_PREFIX = "Sudoic"

    internal val folderLock = Mutex()

    fun syncSchedule(
        context: Context,
        enabled: Boolean,
        intervalHours: Int,
        keep: Int,
    ) {
        val wm = WorkManager.getInstance(context)
        if (!enabled) {
            wm.cancelUniqueWork(UNIQUE_PERIODIC_WORK)
            return
        }
        val safeHours = intervalHours.coerceAtLeast(6).toLong()
        val request = PeriodicWorkRequestBuilder<SudoicAutoBackupWorker>(safeHours, TimeUnit.HOURS)
            .setInputData(
                workDataOf(
                    INPUT_MANUAL to false,
                    INPUT_INTERVAL_HOURS to safeHours.toInt(),
                    "keep" to keep.coerceAtLeast(1),
                ),
            )
            .build()
        wm.enqueueUniquePeriodicWork(
            UNIQUE_PERIODIC_WORK,
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
    }

    fun runNow(context: Context) {
        val request = OneTimeWorkRequestBuilder<SudoicAutoBackupWorker>()
            .setInputData(
                workDataOf(
                    INPUT_MANUAL to true,
                    INPUT_REQUESTED_AT to System.currentTimeMillis(),
                ),
            )
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            UNIQUE_NOW_WORK,
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    internal suspend fun executeBackup(context: Context, db: MusicDatabase, keepOverride: Int? = null) {
        val prefs = context.dataStore.data.first()
        val folderUri = prefs[AutoBackupFolderKey].orEmpty()
        if (folderUri.isBlank()) {
            recordResult(context, "Skipped: no backup folder selected")
            return
        }
        val tree = DocumentFile.fromTreeUri(context, folderUri.toUri())
        if (tree == null || !tree.canWrite()) {
            recordResult(context, "Failed: backup folder is unavailable or not writable")
            return
        }

        val now = LocalDateTime.now()
        val finalName = SudoicAutoBackupPolicy.fileName(APP_PREFIX, db.openHelper.readableDatabase.version, now)
        val tempName = SudoicAutoBackupPolicy.partialName(finalName)
        val tempFile = tree.createFile("application/octet-stream", tempName)
        if (tempFile == null) {
            recordResult(context, "Failed: could not create backup file")
            return
        }

        val stagingZip = File.createTempFile("sudoic_autobackup_", ".zip", context.cacheDir)
        try {
            stagingZip.outputStream().use { fos ->
                fos.zipOutputStream().use { zos ->
                    val backupDir = File(context.cacheDir, "autobackup_stage").apply { mkdirs() }
                    try {
                        db.checkpoint()
                        val dbPath = context.getDatabasePath(InternalDatabase.DB_NAME)
                        val stagedDb = File(backupDir, InternalDatabase.DB_NAME)
                        dbPath.copyTo(stagedDb, overwrite = true)
                        FileInputStream(stagedDb).use { fis ->
                            zos.putNextEntry(ZipEntry(InternalDatabase.DB_NAME))
                            fis.copyTo(zos)
                        }
                        val prefsDir = File(context.filesDir.parent, "datastore")
                        if (prefsDir.exists()) {
                            prefsDir.listFiles()?.forEach { prefFile ->
                                if (prefFile.isFile) {
                                    FileInputStream(prefFile).use { fis ->
                                        zos.putNextEntry(ZipEntry("datastore/${prefFile.name}"))
                                        fis.copyTo(zos)
                                    }
                                }
                            }
                        }
                    } finally {
                        backupDir.deleteRecursively()
                    }
                }
            }

            context.contentResolver.openOutputStream(tempFile.uri)?.use { out ->
                stagingZip.inputStream().use { inp -> inp.copyTo(out, 65_536) }
                out.flush()
            } ?: throw IllegalStateException("Cannot open output stream for backup")

            tempFile.renameTo(finalName)

            val keep = keepOverride ?: prefs[AutoBackupKeepKey] ?: DEFAULT_KEEP
            val names = tree.listFiles().mapNotNull { it.name }
            val toRemove = SudoicAutoBackupPolicy.toDelete(APP_PREFIX, names, keep).toSet()
            if (toRemove.isNotEmpty()) {
                tree.listFiles().forEach { child ->
                    if (child.name in toRemove) {
                        runCatching { child.delete() }
                    }
                }
            }

            val stampText = now.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
            recordResult(context, "Saved $finalName at $stampText", folderUri = folderUri)
        } catch (t: Throwable) {
            Log.e("SudoicAutoBackup", "Auto backup failed", t)
            runCatching { tempFile.delete() }
            recordResult(context, "Failed: ${t.message ?: "unknown error"}")
        } finally {
            stagingZip.delete()
        }
    }

    private suspend fun recordResult(context: Context, message: String, folderUri: String? = null) {
        val nowMs = System.currentTimeMillis()
        context.dataStore.edit { settings ->
            settings[AutoBackupLastRunKey] = nowMs
            settings[AutoBackupLastResultKey] = message
            if (folderUri != null) {
                settings[AutoBackupLastFolderKey] = folderUri
            }
        }
    }
}

class SudoicAutoBackupWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface AutoBackupEntryPoint {
        fun database(): MusicDatabase
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val prefs = applicationContext.dataStore.data.first()
        val manual = inputData.getBoolean(SudoicAutoBackup.INPUT_MANUAL, false)
        if (!manual && prefs[AutoBackupEnabledKey] != true) {
            return@withContext Result.success()
        }
        val entryPoint = EntryPointAccessors.fromApplication(
            applicationContext,
            AutoBackupEntryPoint::class.java,
        )
        SudoicAutoBackup.folderLock.withLock {
            SudoicAutoBackup.executeBackup(applicationContext, entryPoint.database())
        }
        Result.success()
    }
}
