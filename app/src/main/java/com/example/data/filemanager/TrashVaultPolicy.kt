package com.example.data.filemanager

import android.content.Context
import java.io.File

data class TrashOriginRecord(
    val originalPath: String,
    val trashedAtMs: Long
)

/**
 * Pure policy, metadata serialization, path-exclusion, and 30-day retention helpers for
 * per-volume `.FileClawTrash` folders and legacy `file_trash`.
 */
object TrashVaultPolicy {
    const val META_PREFS_NAME = "file_manager_meta"
    const val KEY_TRASH_MAP = "trash_origin_map"
    const val TRASH_DIR_NAME = ".FileClawTrash"
    const val LEGACY_TRASH_DIR_NAME = "file_trash"
    const val RETENTION_DAYS = 30
    const val DAY_MILLIS = 24L * 60L * 60L * 1000L
    const val RETENTION_MS = RETENTION_DAYS.toLong() * DAY_MILLIS

    @Volatile
    private var configuredLegacyTrashDir: String? = null

    @Volatile
    private var configuredVolumeRoots: Set<String> = emptySet()

    private val STANDARD_VOLUME_TRASH_PATTERNS = listOf(
        Regex("^/storage/emulated/\\d+/\\.FileClawTrash(?:/.*)?$", RegexOption.IGNORE_CASE),
        Regex("^/storage/(?!emulated(?:/|$))[^/]+/\\.FileClawTrash(?:/.*)?$", RegexOption.IGNORE_CASE),
        Regex("^/sdcard/\\.FileClawTrash(?:/.*)?$", RegexOption.IGNORE_CASE),
        Regex("^/mnt/media_rw/[^/]+/\\.FileClawTrash(?:/.*)?$", RegexOption.IGNORE_CASE)
    )

    private val LEGACY_APP_FILES_TRASH_REGEX = Regex(
        "^/data/(?:user/\\d+|data)/[^/]+/files/file_trash(?:/.*)?$",
        RegexOption.IGNORE_CASE
    )

    fun configureAppContext(context: Context) {
        val appCtx = context.applicationContext ?: context
        configuredLegacyTrashDir = File(appCtx.filesDir, LEGACY_TRASH_DIR_NAME)
            .absolutePath.replace('\\', '/').trimEnd('/')
        runCatching {
            configuredVolumeRoots = StorageVolumeResolver(appCtx).getMountedVolumes()
                .map { it.rootPath.replace('\\', '/').trimEnd('/') }
                .filter { it.isNotBlank() }
                .toSet()
        }
    }

    fun isTrashPath(path: String?): Boolean =
        isTrashPath(
            path = path,
            legacyTrashDirPath = configuredLegacyTrashDir,
            volumeRoots = configuredVolumeRoots
        )

    /**
     * Matches only real managed Trash roots:
     * 1) `<volume root>/.FileClawTrash` (and descendants)
     * 2) `<app filesDir>/file_trash` (and descendants)
     *
     * Normal user folders such as `/storage/emulated/0/Download/file_trash/foo.pdf` or
     * `/storage/emulated/0/Backups/.FileClawTrash/foo.jpg` return `false`.
     */
    fun isTrashPath(
        path: String?,
        legacyTrashDirPath: String?,
        volumeRoots: Collection<String> = emptyList()
    ): Boolean {
        if (path.isNullOrBlank()) return false
        val normalized = path.replace('\\', '/').trimEnd('/')
        if (normalized.isBlank()) return false

        val cleanLegacy = legacyTrashDirPath?.replace('\\', '/')?.trimEnd('/').orEmpty()
        if (cleanLegacy.isNotEmpty() &&
            (normalized.equals(cleanLegacy, ignoreCase = true) ||
                normalized.startsWith("$cleanLegacy/", ignoreCase = true))
        ) {
            return true
        }
        if (LEGACY_APP_FILES_TRASH_REGEX.matches(normalized)) {
            return true
        }

        for (rawRoot in volumeRoots) {
            val cleanRoot = rawRoot.replace('\\', '/').trimEnd('/')
            if (cleanRoot.isEmpty()) continue
            val trashRoot = "$cleanRoot/$TRASH_DIR_NAME"
            if (normalized.equals(trashRoot, ignoreCase = true) ||
                normalized.startsWith("$trashRoot/", ignoreCase = true)
            ) {
                return true
            }
        }

        return STANDARD_VOLUME_TRASH_PATTERNS.any { it.matches(normalized) }
    }

    /**
     * Returns `true` only when a missing trash entry belongs to an active mounted volume
     * (or the always-mounted app-private `legacyTrashDirPath`) and truly no longer exists.
     * Items on temporarily unmounted SD cards / USB OTG drives return `false` so their
     * `trash_origin_map` metadata is preserved across unmounts.
     */
    fun shouldPruneMissingTrashMetadata(
        trashedPath: String,
        mountedVolumeRoots: Collection<String>,
        legacyTrashDirPath: String,
        fileExists: (String) -> Boolean = { File(it).exists() }
    ): Boolean {
        if (trashedPath.isBlank()) return true
        if (fileExists(trashedPath)) return false

        val cleanPath = trashedPath.replace('\\', '/').trimEnd('/')
        val cleanLegacy = legacyTrashDirPath.replace('\\', '/').trimEnd('/')
        if (cleanLegacy.isNotBlank() &&
            (cleanPath.equals(cleanLegacy, ignoreCase = true) ||
                cleanPath.startsWith("$cleanLegacy/", ignoreCase = true))
        ) {
            return true
        }

        val owningVolumeRoot = StorageVolumeResolver.matchVolumeRootForPath(
            filePath = cleanPath,
            volumeRoots = mountedVolumeRoots.toList()
        )
        return owningVolumeRoot != null
    }

    fun effectiveTrashedAtMs(
        record: TrashOriginRecord?,
        fileLastModifiedMs: Long,
        fallbackNowMs: Long = System.currentTimeMillis()
    ): Long {
        val fromMeta = record?.trashedAtMs ?: 0L
        if (fromMeta > 0L) return fromMeta
        if (fileLastModifiedMs > 0L) return fileLastModifiedMs
        return fallbackNowMs
    }

    fun remainingDays(trashedAtMs: Long, nowMs: Long = System.currentTimeMillis()): Int {
        if (trashedAtMs <= 0L) return RETENTION_DAYS
        val elapsed = (nowMs - trashedAtMs).coerceAtLeast(0L)
        val remaining = (RETENTION_MS - elapsed).coerceAtLeast(0L)
        return ((remaining + DAY_MILLIS - 1L) / DAY_MILLIS).toInt().coerceIn(0, RETENTION_DAYS)
    }

    fun isExpired(trashedAtMs: Long, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (trashedAtMs <= 0L) return false
        return (nowMs - trashedAtMs) >= RETENTION_MS
    }

    fun formatAutoDeleteLabel(trashedAtMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        val days = remainingDays(trashedAtMs, nowMs)
        return when (days) {
            0 -> "Auto-deletes today"
            1 -> "Auto-deletes in 1 day"
            else -> "Auto-deletes in $days days"
        }
    }

    /**
     * Parses `trash_origin_map` supporting both legacy plain string values (`managedPath -> originalPath`)
     * and structured JSON objects (`{ "originalPath": "...", "trashedAtMs": 12345 }`).
     */
    fun parseTrashOriginMap(rawJson: String?): MutableMap<String, TrashOriginRecord> {
        val out = LinkedHashMap<String, TrashOriginRecord>()
        val parsed = parseJsonObject(rawJson) ?: return out
        parsed.forEach { (managedPath, value) ->
            when (value) {
                is Map<*, *> -> {
                    val orig = (value["originalPath"] as? String)?.trim().orEmpty()
                    val tsRaw = value["trashedAtMs"]
                    val ts = when (tsRaw) {
                        is Number -> tsRaw.toLong().coerceAtLeast(0L)
                        is String -> tsRaw.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                        else -> 0L
                    }
                    out[managedPath] = TrashOriginRecord(originalPath = orig, trashedAtMs = ts)
                }
                is String -> {
                    val orig = value.trim()
                    if (orig.isNotEmpty()) {
                        out[managedPath] = TrashOriginRecord(originalPath = orig, trashedAtMs = 0L)
                    }
                }
            }
        }
        return out
    }

    fun encodeTrashOriginMap(map: Map<String, TrashOriginRecord>): String {
        val sb = StringBuilder(map.size * 96 + 4)
        sb.append('{')
        var first = true
        map.forEach { (managedPath, record) ->
            if (!first) sb.append(',')
            first = false
            appendJsonString(sb, managedPath)
            sb.append(":{\"originalPath\":")
            appendJsonString(sb, record.originalPath)
            sb.append(",\"trashedAtMs\":")
            sb.append(record.trashedAtMs)
            sb.append('}')
        }
        sb.append('}')
        return sb.toString()
    }

    fun parseJsonObject(rawJson: String?): Map<String, Any?>? {
        if (rawJson.isNullOrBlank()) return null
        return runCatching { MiniJsonReader(rawJson).readObjectOrNull() }.getOrNull()
    }

    fun appendJsonString(sb: StringBuilder, text: String) {
        sb.append('"')
        for (ch in text) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> {
                    if (ch < ' ') {
                        sb.append("\\u").append(ch.code.toString(16).padStart(4, '0'))
                    } else {
                        sb.append(ch)
                    }
                }
            }
        }
        sb.append('"')
    }

    fun recordTrashedItems(
        context: Context,
        movedPairs: List<Pair<String, String>>,
        trashedAtMs: Long = System.currentTimeMillis()
    ) {
        if (movedPairs.isEmpty()) return
        val prefs = context.getSharedPreferences(META_PREFS_NAME, Context.MODE_PRIVATE)
        val map = parseTrashOriginMap(prefs.getString(KEY_TRASH_MAP, null))
        movedPairs.forEach { (originalPath, trashedPath) ->
            map[trashedPath] = TrashOriginRecord(
                originalPath = originalPath,
                trashedAtMs = trashedAtMs
            )
        }
        prefs.edit().putString(KEY_TRASH_MAP, encodeTrashOriginMap(map)).apply()
    }

    private class MiniJsonReader(private val input: String) {
        private var pos = 0

        fun readObjectOrNull(): Map<String, Any?>? {
            skipWhitespace()
            if (peek() != '{') return null
            return readObject()
        }

        private fun readObject(): Map<String, Any?> {
            expect('{')
            val map = LinkedHashMap<String, Any?>()
            skipWhitespace()
            if (peek() == '}') {
                pos++
                return map
            }
            while (pos < input.length) {
                skipWhitespace()
                val key = readString()
                skipWhitespace()
                expect(':')
                skipWhitespace()
                val value = readValue()
                map[key] = value
                skipWhitespace()
                when (peek()) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return map
                    }
                    else -> throw IllegalArgumentException("Unexpected char at $pos")
                }
            }
            throw IllegalArgumentException("Unterminated object")
        }

        private fun readArray(): List<Any?> {
            expect('[')
            val list = ArrayList<Any?>()
            skipWhitespace()
            if (peek() == ']') {
                pos++
                return list
            }
            while (pos < input.length) {
                skipWhitespace()
                list.add(readValue())
                skipWhitespace()
                when (peek()) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return list
                    }
                    else -> throw IllegalArgumentException("Unexpected char in array at $pos")
                }
            }
            throw IllegalArgumentException("Unterminated array")
        }

        private fun readValue(): Any? {
            skipWhitespace()
            return when (val ch = peek()) {
                '{' -> readObject()
                '[' -> readArray()
                '"' -> readString()
                't' -> {
                    if (input.startsWith("true", pos)) {
                        pos += 4
                        true
                    } else throw IllegalArgumentException("Invalid literal at $pos")
                }
                'f' -> {
                    if (input.startsWith("false", pos)) {
                        pos += 5
                        false
                    } else throw IllegalArgumentException("Invalid literal at $pos")
                }
                'n' -> {
                    if (input.startsWith("null", pos)) {
                        pos += 4
                        null
                    } else throw IllegalArgumentException("Invalid literal at $pos")
                }
                else -> {
                    if (ch == '-' || ch.isDigit()) {
                        readNumber()
                    } else {
                        throw IllegalArgumentException("Unexpected char '$ch' at $pos")
                    }
                }
            }
        }

        private fun readString(): String {
            expect('"')
            val sb = StringBuilder()
            while (pos < input.length) {
                val ch = input[pos++]
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= input.length) throw IllegalArgumentException("Unterminated escape")
                        when (val esc = input[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > input.length) throw IllegalArgumentException("Bad unicode escape")
                                val hex = input.substring(pos, pos + 4)
                                sb.append(hex.toInt(16).toChar())
                                pos += 4
                            }
                            else -> sb.append(esc)
                        }
                    }
                    else -> sb.append(ch)
                }
            }
            throw IllegalArgumentException("Unterminated string")
        }

        private fun readNumber(): Number {
            val start = pos
            while (pos < input.length) {
                val c = input[pos]
                if (c in '0'..'9' || c == '-' || c == '+' || c == '.' || c == 'e' || c == 'E') {
                    pos++
                } else {
                    break
                }
            }
            val token = input.substring(start, pos)
            return token.toLongOrNull() ?: token.toDouble()
        }

        private fun skipWhitespace() {
            while (pos < input.length && input[pos].isWhitespace()) {
                pos++
            }
        }

        private fun peek(): Char = if (pos < input.length) input[pos] else '\u0000'

        private fun expect(expected: Char) {
            if (pos >= input.length || input[pos] != expected) {
                throw IllegalArgumentException("Expected '$expected' at $pos")
            }
            pos++
        }
    }
}
