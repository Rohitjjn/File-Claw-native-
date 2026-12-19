package com.example.core.audio

import com.example.core.format.FileKind
import com.example.core.format.FormatRegistry
import com.example.data.RecentFileEntity
import java.io.File
import java.util.Locale
import kotlin.math.abs

/**
 * Repeat modes matching the editorial reference state machine.
 * Default on fresh player session is [ALL]; cycling order is ALL -> ONE -> OFF -> ALL.
 */
enum class RepeatMode {
    ALL,
    ONE,
    OFF;

    fun next(): RepeatMode = when (this) {
        ALL -> ONE
        ONE -> OFF
        OFF -> ALL
    }

    val toastLabel: String
        get() = when (this) {
            ALL -> "Repeat all"
            ONE -> "Repeat current track"
            OFF -> "Repeat off"
        }
}

/** Deterministic warm editorial artwork gradient + center vinyl accent variant. */
data class EditorialTrackVariant(
    val startHex: Long,
    val endHex: Long,
    val accentHex: Long
)

/** Real audio track entry backing both the main player and playlist queue. */
data class AudioTrack(
    val id: String,
    val path: String,
    val fileName: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val durationMs: Long = 0L,
    val sizeBytes: Long = 0L,
    val lastModifiedMs: Long = 0L,
    val contentUri: String? = null,
    val formatLabel: String = "",
    val bitrateBps: Long? = null,
    val sampleRateHz: Int? = null,
    val mimeType: String = "audio/*",
    val metadataLoaded: Boolean = false
) {
    val parentFolder: String
        get() = File(path).parent ?: ""

    val extension: String
        get() = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)

    val artworkCacheKey: String
        get() = AudioArtworkPolicy.buildCacheKey(path, lastModifiedMs, sizeBytes)

    fun toRecentFileEntity(): RecentFileEntity = RecentFileEntity(
        name = fileName,
        path = path,
        extension = extension,
        size = sizeBytes,
        lastOpened = lastModifiedMs.takeIf { it > 0L } ?: System.currentTimeMillis(),
        sourceUri = contentUri
    )
}

/** Row displayed inside the Audio Properties modal. */
data class AudioPropertyRow(
    val label: String,
    val value: String
)

/**
 * Pure-Kotlin helpers for audio identification, natural sorting, formatting,
 * metadata fallback chains, and deterministic editorial palette variants.
 */
object AudioFilePolicy {

    /**
     * Five warm editorial gradient + vinyl center accent variants copied verbatim
     * from the Round 19 reference specification.
     */
    val EDITORIAL_VARIANTS: List<EditorialTrackVariant> = listOf(
        EditorialTrackVariant(0xFFEDE7DC, 0xFFDFD5C3, 0xFFD97757),
        EditorialTrackVariant(0xFFEAD9CE, 0xFFDEC2B2, 0xFFC56546),
        EditorialTrackVariant(0xFFE4E6DF, 0xFFCFD4C7, 0xFF7C8B74),
        EditorialTrackVariant(0xFFECE9E2, 0xFFDCD6CA, 0xFFB87A56),
        EditorialTrackVariant(0xFFE8DFD3, 0xFFD6C7B4, 0xFF8C6D53)
    )

    private val EXTRA_AUDIO_EXTENSIONS = setOf(
        "mp3", "mp2", "wav", "wave", "ogg", "oga", "opus", "spx",
        "m4a", "aac", "m4b", "3ga", "flac", "mid", "midi", "kar",
        "amr", "awb", "wma", "mka", "aiff", "aif", "ape", "wv"
    )

    /** Fast extension-based audio check matching [FormatRegistry] plus standard audio suffixes. */
    fun isAudioExtension(extensionOrName: String): Boolean {
        val ext = extensionOrName.substringAfterLast('.').trim().lowercase(Locale.ROOT)
        if (ext.isEmpty()) return false
        if (ext in EXTRA_AUDIO_EXTENSIONS) return true
        return FormatRegistry.byExtension(ext)?.kind == FileKind.AUDIO
    }

    fun isAudioEntity(entity: RecentFileEntity): Boolean {
        val ext = entity.extension.ifBlank { entity.name.substringAfterLast('.', "") }
        return isAudioExtension(ext)
    }

    fun variantForTrack(trackKey: String): EditorialTrackVariant {
        val idx = abs(trackKey.hashCode()) % EDITORIAL_VARIANTS.size
        return EDITORIAL_VARIANTS[idx]
    }

    fun editionLabel(indexZeroBased: Int): String {
        val num = (indexZeroBased + 1).coerceAtLeast(1)
        return String.format(Locale.US, "No. %02d", num)
    }

    fun trackCountSubtitle(count: Int, folderName: String): String {
        val noun = if (count == 1) "track" else "tracks"
        val cleanFolder = folderName.trim().ifBlank { "Folder Queue" }
        return "$count $noun • $cleanFolder"
    }

    /** Formats milliseconds as `MM:SS` under 1 hour, or `H:MM:SS` for 1 hour or longer. */
    fun formatTimestamp(ms: Long): String {
        val totalSeconds = (ms.coerceAtLeast(0L)) / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    /** Applies the required metadata fallback chain: MediaStore -> Retriever -> Filename. */
    fun resolveDisplayTitle(
        mediaStoreTitle: String?,
        retrieverTitle: String?,
        fileName: String
    ): String {
        val ms = sanitizeMeta(mediaStoreTitle)
        if (ms != null) return ms
        val ret = sanitizeMeta(retrieverTitle)
        if (ret != null) return ret
        return cleanTitleFromFileName(fileName)
    }

    /** Applies the required artist fallback chain: MediaStore -> Retriever -> "Unknown Artist". */
    fun resolveDisplayArtist(
        mediaStoreArtist: String?,
        retrieverArtist: String?
    ): String {
        val ms = sanitizeArtist(mediaStoreArtist)
        if (ms != null) return ms
        val ret = sanitizeArtist(retrieverArtist)
        if (ret != null) return ret
        return "Unknown Artist"
    }

    private fun sanitizeMeta(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        return trimmed.takeIf { it.isNotEmpty() && !it.equals("<unknown>", ignoreCase = true) }
    }

    private fun sanitizeArtist(raw: String?): String? {
        val trimmed = sanitizeMeta(raw) ?: return null
        return trimmed.takeIf { !it.equals("unknown", ignoreCase = true) }
    }

    fun cleanTitleFromFileName(fileName: String): String {
        val base = fileName.substringBeforeLast('.').ifBlank { fileName }
        return base.replace('_', ' ').trim().ifBlank { "Untitled Track" }
    }

    fun formatLabelForExtension(extension: String, mimeType: String? = null): String {
        val ext = extension.lowercase(Locale.ROOT)
        return when (ext) {
            "flac" -> "FLAC Lossless"
            "wav", "wave" -> "WAV PCM"
            "mp3", "mp2" -> "MP3 Audio"
            "m4a", "m4b" -> "M4A / AAC"
            "aac" -> "AAC Audio"
            "ogg", "oga" -> "Ogg Vorbis"
            "opus" -> "Opus Audio"
            "amr", "awb" -> "AMR Voice"
            "aiff", "aif" -> "AIFF Audio"
            "wma" -> "WMA Audio"
            "mid", "midi", "kar" -> "MIDI"
            "mka" -> "Matroska Audio"
            "ape" -> "Monkey's Audio"
            "wv" -> "WavPack"
            else -> mimeType?.substringAfter('/')?.uppercase(Locale.ROOT)?.let { "$it Audio" }
                ?: ext.uppercase(Locale.ROOT).ifBlank { "Audio" }
        }
    }

    fun mimeTypeForExtension(extension: String): String = when (extension.lowercase(Locale.ROOT)) {
        "mp3", "mp2" -> "audio/mpeg"
        "wav", "wave" -> "audio/wav"
        "m4a", "m4b", "3ga" -> "audio/mp4"
        "aac" -> "audio/aac"
        "flac" -> "audio/flac"
        "ogg", "oga", "spx" -> "audio/ogg"
        "opus" -> "audio/opus"
        "mid", "midi", "kar" -> "audio/midi"
        "amr" -> "audio/amr"
        "awb" -> "audio/amr-wb"
        "aiff", "aif" -> "audio/aiff"
        "wma" -> "audio/x-ms-wma"
        else -> "audio/*"
    }

    fun formatBitrate(bitrateBps: Long?): String {
        val bps = bitrateBps ?: return "Unknown"
        if (bps <= 0L) return "Unknown"
        val kbps = (bps / 1000L).coerceAtLeast(1L)
        return String.format(Locale.US, "%,d kbps", kbps)
    }

    fun formatSampleRate(sampleRateHz: Int?): String {
        val hz = sampleRateHz ?: return "Unknown"
        if (hz <= 0) return "Unknown"
        return String.format(Locale.US, "%.1f kHz", hz / 1000.0)
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB")
        var value = bytes.toDouble()
        var unitIdx = 0
        while (value >= 1024.0 && unitIdx < units.lastIndex) {
            value /= 1024.0
            unitIdx++
        }
        return if (unitIdx == 0) {
            String.format(Locale.US, "%d %s", bytes, units[unitIdx])
        } else {
            String.format(Locale.US, "%.1f %s", value, units[unitIdx])
        }
    }

    fun buildPropertiesRows(track: AudioTrack): List<AudioPropertyRow> {
        val location = track.parentFolder.ifBlank { "/" }
        val fmt = track.formatLabel.ifBlank { formatLabelForExtension(track.extension, track.mimeType) }
        return listOf(
            AudioPropertyRow("Title", track.title),
            AudioPropertyRow("Artist", track.artist),
            AudioPropertyRow("File name", track.fileName),
            AudioPropertyRow("Location", if (location.endsWith("/")) location else "$location/"),
            AudioPropertyRow("Format", fmt),
            AudioPropertyRow("Bitrate", formatBitrate(track.bitrateBps)),
            AudioPropertyRow("Sample rate", formatSampleRate(track.sampleRateHz)),
            AudioPropertyRow("Duration", formatTimestamp(track.durationMs)),
            AudioPropertyRow("File size", formatFileSize(track.sizeBytes))
        )
    }

    /**
     * Natural alphanumeric comparator for parent-folder track ordering
     * (e.g., `Track 2.mp3` precedes `Track 10.mp3`).
     */
    val naturalFileNameComparator: Comparator<String> = Comparator { a, b ->
        compareNatural(a, b)
    }

    fun compareNatural(a: String, b: String): Int {
        var i = 0
        var j = 0
        val lenA = a.length
        val lenB = b.length
        while (i < lenA && j < lenB) {
            val ca = a[i]
            val cb = b[j]
            if (ca.isDigit() && cb.isDigit()) {
                var endA = i
                while (endA < lenA && a[endA].isDigit()) endA++
                var endB = j
                while (endB < lenB && b[endB].isDigit()) endB++

                val numA = a.substring(i, endA).trimStart('0').ifEmpty { "0" }
                val numB = b.substring(j, endB).trimStart('0').ifEmpty { "0" }
                if (numA.length != numB.length) return numA.length.compareTo(numB.length)
                val cmpDigits = numA.compareTo(numB)
                if (cmpDigits != 0) return cmpDigits

                val cmpRawLen = (endA - i).compareTo(endB - j)
                if (cmpRawLen != 0) return cmpRawLen
                i = endA
                j = endB
            } else {
                val cmpChar = ca.lowercaseChar().compareTo(cb.lowercaseChar())
                if (cmpChar != 0) return cmpChar
                i++
                j++
            }
        }
        return lenA.compareTo(lenB)
    }
}
