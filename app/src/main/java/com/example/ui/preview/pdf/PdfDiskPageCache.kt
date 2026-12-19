package com.example.ui.preview.pdf

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.example.core.format.PdfFastPathPolicy
import java.io.File
import java.io.FileOutputStream

/**
 * Bounded ~64 MB on-disk page cache stored under `cacheDir/pdf_page_cache`.
 * Keys include `path|size|mtime|page|budget` hashed cleanly to filenames with atomic temp writes.
 */
internal class PdfDiskPageCache(
    private val cacheRoot: File,
    private val maxBytes: Long = PdfFastPathPolicy.DISK_CACHE_MAX_BYTES
) {
    private val cacheDir = File(cacheRoot, PdfFastPathPolicy.DISK_CACHE_DIR_NAME)
    private val lock = Any()

    fun get(
        path: String,
        sizeBytes: Long,
        lastModifiedMs: Long,
        pageIndex: Int,
        budgetTag: String
    ): Bitmap? {
        val target = entryFile(path, sizeBytes, lastModifiedMs, pageIndex, budgetTag)
        if (!target.isFile || target.length() <= 0L) return null
        return runCatching {
            val opts = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeFile(target.absolutePath, opts)?.also {
                target.setLastModified(System.currentTimeMillis())
            }
        }.getOrNull()
    }

    fun put(
        path: String,
        sizeBytes: Long,
        lastModifiedMs: Long,
        pageIndex: Int,
        budgetTag: String,
        bitmap: Bitmap
    ) {
        if (bitmap.isRecycled) return
        synchronized(lock) {
            if (!cacheDir.exists() && !cacheDir.mkdirs()) return
            val target = entryFile(path, sizeBytes, lastModifiedMs, pageIndex, budgetTag)
            val tempFile = File(cacheDir, "${target.name}.tmp.${System.nanoTime()}")
            val wrote = runCatching {
                FileOutputStream(tempFile).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                    out.fd.sync()
                }
            }.isSuccess
            if (wrote && tempFile.isFile && tempFile.length() > 0L) {
                if (target.exists()) target.delete()
                if (!tempFile.renameTo(target)) {
                    tempFile.delete()
                }
            } else {
                tempFile.delete()
            }
            evictIfOverBudgetLocked()
        }
    }

    private fun entryFile(
        path: String,
        sizeBytes: Long,
        lastModifiedMs: Long,
        pageIndex: Int,
        budgetTag: String
    ): File {
        val name = PdfFastPathPolicy.buildDiskFileName(
            path = path,
            sizeBytes = sizeBytes,
            lastModifiedMs = lastModifiedMs,
            pageIndex = pageIndex,
            budgetTag = budgetTag
        )
        return File(cacheDir, name)
    }

    private fun evictIfOverBudgetLocked() {
        val files = cacheDir.listFiles { file -> file.isFile && !file.name.endsWith(".tmp") } ?: return
        val entries = files.map { f ->
            PdfFastPathPolicy.DiskCacheEntry(
                key = f.name,
                sizeBytes = f.length(),
                lastAccessMs = f.lastModified()
            )
        }
        val victims = PdfFastPathPolicy.computeEvictionVictims(entries, maxBytes)
        if (victims.isEmpty()) return
        val victimNames = victims.mapTo(HashSet(victims.size)) { it.key }
        files.forEach { file ->
            if (file.name in victimNames) {
                file.delete()
            }
        }
    }
}
