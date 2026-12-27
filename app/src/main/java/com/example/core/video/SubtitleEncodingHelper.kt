package com.example.core.video

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * Pure + IO helper for importing SAF subtitle files (`OpenDocument`) and transcoding
 * text subtitles using the user-selected encoding so Hindi/Devanagari and international
 * scripts render cleanly in both Media3 and libVLC.
 */
object SubtitleEncodingHelper {
    private val BINARY_SUBTITLE_EXTS = setOf("sup", "idx", "sub")
    private val SAFE_NAME_REGEX = Regex("[^A-Za-z0-9._-]")

    /** Decodes raw subtitle bytes using BOM detection or the chosen [encodingPreset]. */
    fun decodeBytes(bytes: ByteArray, encodingPreset: SubtitleEncodingPreset): String {
        if (bytes.isEmpty()) return ""
        // Honor explicit UTF BOMs first when in Auto mode.
        if (encodingPreset == SubtitleEncodingPreset.AUTO) {
            if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
                return String(bytes, 3, bytes.size - 3, StandardCharsets.UTF_8)
            }
            if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
                return String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16LE)
            }
            if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
                return String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16BE)
            }
            return String(bytes, StandardCharsets.UTF_8)
        }
        val charset = encodingPreset.charsetName
            ?.let { name -> runCatching { Charset.forName(name) }.getOrNull() }
            ?: StandardCharsets.UTF_8
        return String(bytes, charset).removePrefix("\uFEFF")
    }

    /** Returns a UTF-8 transcoded cache file for text subtitles (leaves binary PGS/VobSub untouched). */
    suspend fun prepareSubtitleFile(
        context: Context,
        sourcePath: String,
        encodingPreset: SubtitleEncodingPreset
    ): File = withContext(Dispatchers.IO) {
        val source = File(sourcePath)
        val ext = source.extension.lowercase(Locale.US)
        if (!source.exists() || ext in BINARY_SUBTITLE_EXTS) return@withContext source
        if (encodingPreset == SubtitleEncodingPreset.AUTO || encodingPreset == SubtitleEncodingPreset.UTF_8) {
            return@withContext source
        }
        runCatching {
            val outDir = File(context.cacheDir, "subtitles").apply { mkdirs() }
            val safeBase = source.nameWithoutExtension.replace(SAFE_NAME_REGEX, "_").take(48)
            val outFile = File(outDir, "${safeBase}_${encodingPreset.name.lowercase(Locale.US)}.$ext")
            val text = decodeBytes(source.readBytes(), encodingPreset)
            outFile.writeText(text, StandardCharsets.UTF_8)
            outFile
        }.getOrDefault(source)
    }

    /** Copies a user-picked SAF subtitle URI into `cacheDir/subtitles/` and returns a [SubtitleSidecarCandidate]. */
    suspend fun importFromUri(
        context: Context,
        uri: Uri,
        encodingPreset: SubtitleEncodingPreset
    ): SubtitleSidecarCandidate? = withContext(Dispatchers.IO) {
        runCatching {
            val displayName = resolveDisplayName(context, uri) ?: "external_subtitle.srt"
            val ext = displayName.substringAfterLast('.', missingDelimiterValue = "srt").lowercase(Locale.US)
            val outDir = File(context.cacheDir, "subtitles").apply { mkdirs() }
            val safeName = displayName.replace(SAFE_NAME_REGEX, "_").take(80)
            val outFile = File(outDir, "picked_${System.currentTimeMillis()}_$safeName")
            val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@runCatching null
            if (ext in BINARY_SUBTITLE_EXTS) {
                outFile.writeBytes(rawBytes)
            } else {
                val decoded = decodeBytes(rawBytes, encodingPreset)
                outFile.writeText(decoded, StandardCharsets.UTF_8)
            }
            SubtitleSidecarCandidate(
                path = outFile.absolutePath,
                fileName = displayName,
                extension = ext,
                languageCode = null,
                displayLabel = displayName.substringBeforeLast('.').ifBlank { displayName } + " (${ext.uppercase(Locale.US)})",
                isExactMatch = false
            )
        }.getOrNull()
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0)?.takeIf { it.isNotBlank() } else null
        }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')
}
