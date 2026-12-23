package com.example.core.video

import android.content.Context
import android.content.SharedPreferences

/**
 * Thin `SharedPreferences` wrapper around [VideoResumePolicy] (`video_resume_prefs`).
 * Stores path -> last positionMs plus an access-order index trimmed to `<= 256` entries.
 */
class VideoResumeStore(context: Context) {

    private companion object {
        const val KEY_ORDER_PREFIX = "__ts__:"
        const val KEY_LAST_ACTIVE_PATH = "__last_active_path__"
    }

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(VideoResumePolicy.PREFS_NAME, Context.MODE_PRIVATE)

    fun saveLastActivePath(path: String) {
        if (path.isBlank()) return
        prefs.edit().putString(KEY_LAST_ACTIVE_PATH, path).apply()
    }

    fun loadLastActivePath(): String? =
        prefs.getString(KEY_LAST_ACTIVE_PATH, null)?.takeIf { it.isNotBlank() }

    fun loadPosition(path: String): Long {
        if (path.isBlank()) return 0L
        return prefs.getLong(path, 0L).coerceAtLeast(0L)
    }

    /** Returns a snapshot of all saved video resume positions (path -> positionMs). */
    fun loadAllPositions(): Map<String, Long> {
        val result = HashMap<String, Long>()
        for ((key, value) in prefs.all) {
            if (key.startsWith(KEY_ORDER_PREFIX) || key == KEY_LAST_ACTIVE_PATH) continue
            if (value is Long && value >= VideoResumePolicy.MIN_RESUME_MS) {
                result[key] = value
            }
        }
        return result
    }

    fun savePosition(path: String, positionMs: Long, durationMs: Long = 0L) {
        if (path.isBlank()) return
        val clamped = positionMs.coerceAtLeast(0L)
        val decision = if (durationMs > 0L) {
            VideoResumePolicy.decideResume(clamped, durationMs)
        } else {
            if (clamped >= VideoResumePolicy.MIN_RESUME_MS) VideoResumeAction.RESUME else VideoResumeAction.START_OVER
        }
        val editor = prefs.edit()
        if (decision == VideoResumeAction.END_NEAR || clamped < VideoResumePolicy.MIN_RESUME_MS) {
            editor.remove(path)
            editor.remove(KEY_ORDER_PREFIX + path)
        } else {
            editor.putLong(path, clamped)
            editor.putLong(KEY_ORDER_PREFIX + path, System.currentTimeMillis())
        }
        trimIfNeeded(editor, protectedKey = path)
        editor.apply()
    }

    fun clearPosition(path: String) {
        if (path.isBlank()) return
        prefs.edit()
            .remove(path)
            .remove(KEY_ORDER_PREFIX + path)
            .apply()
    }

    private fun trimIfNeeded(editor: SharedPreferences.Editor, protectedKey: String? = null) {
        val all = prefs.all
        val pathTimestamps = mutableListOf<Pair<String, Long>>()
        for ((key, value) in all) {
            if (key.startsWith(KEY_ORDER_PREFIX) || key == KEY_LAST_ACTIVE_PATH || key == protectedKey) continue
            if (value is Long) {
                val ts = (all[KEY_ORDER_PREFIX + key] as? Long) ?: 0L
                pathTimestamps.add(key to ts)
            }
        }
        val orderedOldestFirst = pathTimestamps.sortedBy { it.second }.map { it.first }
        for (evicted in VideoResumePolicy.keysToEvict(orderedOldestFirst, VideoResumePolicy.MAX_ENTRIES - 1)) {
            editor.remove(evicted)
            editor.remove(KEY_ORDER_PREFIX + evicted)
        }
    }
}
