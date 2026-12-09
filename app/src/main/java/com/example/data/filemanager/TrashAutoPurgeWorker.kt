package com.example.data.filemanager

import android.content.Context
import android.media.MediaScannerConnection
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Daily background worker that permanently purges items in all `.FileClawTrash` folders
 * and legacy `file_trash` whose `trashedAtMs` is 30 days or older.
 */
class TrashAutoPurgeWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val nowMs = System.currentTimeMillis()
        val prefs = applicationContext.getSharedPreferences(
            TrashVaultPolicy.META_PREFS_NAME,
            Context.MODE_PRIVATE
        )
        val originMap = TrashVaultPolicy.parseTrashOriginMap(
            prefs.getString(TrashVaultPolicy.KEY_TRASH_MAP, null)
        )
        val legacyTrashDir = File(applicationContext.filesDir, TrashVaultPolicy.LEGACY_TRASH_DIR_NAME)
        val trashDirs = StorageVolumeResolver(applicationContext).getAllVolumeTrashDirectories(legacyTrashDir)

        val scannedDeletedPaths = LinkedHashSet<String>()
        var metadataChanged = false

        for (dir in trashDirs) {
            if (!dir.exists() || !dir.isDirectory) continue
            val children = dir.listFiles() ?: continue
            for (item in children) {
                if (item.name == ".nomedia") continue
                val key = item.absolutePath
                val record = originMap[key]
                val trashedAtMs = TrashVaultPolicy.effectiveTrashedAtMs(
                    record = record,
                    fileLastModifiedMs = item.lastModified(),
                    fallbackNowMs = nowMs
                )
                if (record == null || record.trashedAtMs <= 0L) {
                    // Persist discovered timestamp so legacy/orphaned files age out predictably over 30 days
                    originMap[key] = TrashOriginRecord(
                        originalPath = record?.originalPath.orEmpty(),
                        trashedAtMs = trashedAtMs
                    )
                    metadataChanged = true
                }
                if (TrashVaultPolicy.isExpired(trashedAtMs, nowMs)) {
                    val itemPaths = FileTransferExecutor.collectIndividualFilePaths(listOf(item))
                    if (FileTransferExecutor.deleteRecursively(item)) {
                        scannedDeletedPaths.addAll(itemPaths)
                        originMap.remove(key)
                        metadataChanged = true
                    }
                }
            }
        }

        // Prune dangling metadata keys for manually deleted trash items
        val iter = originMap.keys.iterator()
        while (iter.hasNext()) {
            val path = iter.next()
            if (!File(path).exists()) {
                iter.remove()
                metadataChanged = true
            }
        }

        if (metadataChanged) {
            prefs.edit()
                .putString(TrashVaultPolicy.KEY_TRASH_MAP, TrashVaultPolicy.encodeTrashOriginMap(originMap))
                .apply()
        }

        if (scannedDeletedPaths.isNotEmpty()) {
            scannedDeletedPaths.toList().chunked(500).forEach { chunk ->
                runCatching {
                    MediaScannerConnection.scanFile(
                        applicationContext,
                        chunk.toTypedArray(),
                        null,
                        null
                    )
                }
            }
        }

        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "trash_30day_auto_purge"

        fun scheduleDaily(context: Context) {
            val request = PeriodicWorkRequestBuilder<TrashAutoPurgeWorker>(1, TimeUnit.DAYS)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
                .build()
            runCatching {
                WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                    WORK_NAME,
                    ExistingPeriodicWorkPolicy.KEEP,
                    request
                )
            }
        }
    }
}
