package com.example.data.filemanager

import android.content.Context
import com.example.domain.filemanager.CachedCategoryStats
import com.example.domain.filemanager.CategoryStat
import com.example.domain.filemanager.StorageCategory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.io.File

/**
 * Persistent SharedPreferences cache storing the 6 MediaStore category counts, byte footprints,
 * and external MediaStore generation token. Emits cached state immediately at 0ms on construction.
 */
class CategoryStatsCache(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _statsFlow = MutableStateFlow(loadFromPrefs())
    val statsFlow: StateFlow<CachedCategoryStats?> = _statsFlow.asStateFlow()

    fun getCurrent(): CachedCategoryStats? = _statsFlow.value

    fun saveAndEmit(stats: CachedCategoryStats) {
        _statsFlow.value = stats
        prefs.edit()
            .putString(KEY_CACHED_STATS_JSON, encode(stats))
            .putBoolean(KEY_DIRTY, false)
            .apply()
    }

    fun markDirty() {
        prefs.edit().putBoolean(KEY_DIRTY, true).apply()
    }

    fun isDirty(): Boolean = prefs.getBoolean(KEY_DIRTY, false)

    /**
     * Immediately reflects in-app file mutations (delete / move / copy / rename) in the StateFlow
     * before background MediaStore reconciliation completes.
     */
    fun applyOptimisticDelta(category: StorageCategory, countDelta: Int, bytesDelta: Long) {
        val current = _statsFlow.value ?: return
        val updated = current.applyDelta(category, countDelta, bytesDelta)
            .copy(updatedAtMs = System.currentTimeMillis())
        _statsFlow.value = updated
        prefs.edit().putString(KEY_CACHED_STATS_JSON, encode(updated)).apply()
    }

    fun adjustForFiles(files: List<File>, isRemoval: Boolean) {
        if (files.isEmpty()) return
        val sign = if (isRemoval) -1 else 1
        var updated = _statsFlow.value ?: return
        var changed = false
        for (file in files) {
            if (file.isDirectory) continue
            val category = classifyExtension(file.extension.lowercase()) ?: continue
            val size = runCatching { file.length().coerceAtLeast(0L) }.getOrDefault(0L)
            updated = updated.applyDelta(category, sign, sign * size)
            changed = true
        }
        if (changed) {
            val stamped = updated.copy(updatedAtMs = System.currentTimeMillis())
            _statsFlow.value = stamped
            prefs.edit().putString(KEY_CACHED_STATS_JSON, encode(stamped)).apply()
        }
    }

    private fun loadFromPrefs(): CachedCategoryStats? {
        return decode(prefs.getString(KEY_CACHED_STATS_JSON, null))
    }

    companion object {
        private const val PREFS_NAME = "file_manager_category_cache"
        private const val KEY_CACHED_STATS_JSON = "cached_category_stats_v2"
        private const val KEY_DIRTY = "cached_category_dirty_v2"

        private val IMAGE_EXTS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif")
        private val VIDEO_EXTS = setOf("mp4", "mkv", "webm", "avi", "mov", "3gp", "m4v")
        private val AUDIO_EXTS = setOf("mp3", "wav", "m4a", "aac", "flac", "ogg", "opus", "wma")
        private val DOC_EXTS = setOf(
            "pdf", "doc", "docx", "docm", "dotx", "dotm",
            "xls", "xlsx", "xlsm", "csv", "tsv",
            "ppt", "pptx", "odp", "odt", "ods",
            "txt", "md", "markdown", "rtf", "epub", "log",
            "json", "xml", "html", "htm"
        )
        private val APK_EXTS = setOf("apk", "aab", "apks", "xapk")
        private val ARCHIVE_EXTS = setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz", "cbz", "jar")

        fun classifyExtension(ext: String): StorageCategory? = when (ext.lowercase()) {
            in IMAGE_EXTS -> StorageCategory.IMAGES
            in VIDEO_EXTS -> StorageCategory.VIDEOS
            in AUDIO_EXTS -> StorageCategory.AUDIO
            in DOC_EXTS -> StorageCategory.DOCUMENTS
            in APK_EXTS -> StorageCategory.APKS
            in ARCHIVE_EXTS -> StorageCategory.ARCHIVES
            else -> null
        }

        fun encode(stats: CachedCategoryStats): String {
            return JSONObject().apply {
                put("gen", stats.mediaStoreGeneration)
                put("ts", stats.updatedAtMs)
                put("imgC", stats.images.count)
                put("imgB", stats.images.totalBytes)
                put("vidC", stats.videos.count)
                put("vidB", stats.videos.totalBytes)
                put("audC", stats.audio.count)
                put("audB", stats.audio.totalBytes)
                put("docC", stats.documents.count)
                put("docB", stats.documents.totalBytes)
                put("apkC", stats.apks.count)
                put("apkB", stats.apks.totalBytes)
                put("arcC", stats.archives.count)
                put("arcB", stats.archives.totalBytes)
            }.toString()
        }

        fun decode(raw: String?): CachedCategoryStats? {
            if (raw.isNullOrBlank()) return null
            return runCatching {
                val obj = JSONObject(raw)
                CachedCategoryStats(
                    images = CategoryStat(obj.optInt("imgC", 0), obj.optLong("imgB", 0L)),
                    videos = CategoryStat(obj.optInt("vidC", 0), obj.optLong("vidB", 0L)),
                    audio = CategoryStat(obj.optInt("audC", 0), obj.optLong("audB", 0L)),
                    documents = CategoryStat(obj.optInt("docC", 0), obj.optLong("docB", 0L)),
                    apks = CategoryStat(obj.optInt("apkC", 0), obj.optLong("apkB", 0L)),
                    archives = CategoryStat(obj.optInt("arcC", 0), obj.optLong("arcB", 0L)),
                    mediaStoreGeneration = obj.optLong("gen", -1L),
                    updatedAtMs = obj.optLong("ts", 0L)
                )
            }.getOrNull()
        }
    }
}
