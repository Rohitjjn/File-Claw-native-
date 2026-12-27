package com.example.core.video

import java.util.Locale

/** Ranked subtitle sidecar file matched to a video basename. */
data class SubtitleSidecarCandidate(
    val path: String,
    val fileName: String,
    val extension: String,
    val languageCode: String?,
    val displayLabel: String,
    val isExactMatch: Boolean
)

/**
 * Pure-Kotlin sidecar subtitle discovery and deterministic ranking policy:
 * - Exact case-insensitive basename match wins over language-suffixed variants.
 * - Extension priority: `.srt` > `.vtt` > `.ass` > `.ssa`.
 * - Language suffixes like `movie.en.srt` or `movie.hi-IN.vtt` produce clean human labels.
 */
object SubtitleSidecarPolicy {
    val EXTENSION_PRIORITY: Map<String, Int> = mapOf(
        "srt" to 0,
        "vtt" to 1,
        "ass" to 2,
        "ssa" to 3,
        "ttml" to 4,
        "xml" to 5,
        "tx3g" to 6,
        "sup" to 7,
        "idx" to 8,
        "sub" to 9
    )

    private val KNOWN_LANGUAGES: Map<String, String> = mapOf(
        "en" to "English",
        "eng" to "English",
        "hi" to "Hindi",
        "hin" to "Hindi",
        "es" to "Spanish",
        "spa" to "Spanish",
        "fr" to "French",
        "fre" to "French",
        "fra" to "French",
        "de" to "German",
        "ger" to "German",
        "deu" to "German",
        "ja" to "Japanese",
        "jpn" to "Japanese",
        "ko" to "Korean",
        "kor" to "Korean",
        "zh" to "Chinese",
        "pt" to "Portuguese",
        "ar" to "Arabic",
        "ru" to "Russian",
        "it" to "Italian"
    )

    fun rankSidecars(videoFileName: String, candidatePaths: List<String>): List<SubtitleSidecarCandidate> {
        val videoBase = videoFileName.substringBeforeLast('.').lowercase(Locale.US)
        if (videoBase.isBlank()) return emptyList()

        return candidatePaths.mapNotNull { fullPath ->
            val name = fullPath.substringAfterLast('/').substringAfterLast('\\')
            val ext = name.substringAfterLast('.', missingDelimiterValue = "").lowercase(Locale.US)
            if (ext !in EXTENSION_PRIORITY) return@mapNotNull null

            val stem = name.substringBeforeLast('.')
            val stemLower = stem.lowercase(Locale.US)
            when {
                stemLower == videoBase -> SubtitleSidecarCandidate(
                    path = fullPath,
                    fileName = name,
                    extension = ext,
                    languageCode = null,
                    displayLabel = "Sidecar (${ext.uppercase(Locale.US)})",
                    isExactMatch = true
                )
                stemLower.startsWith("$videoBase.") && stem.length > videoBase.length + 1 -> {
                    val rawSuffix = stem.substring(videoBase.length + 1)
                    val label = parseLanguageLabel(rawSuffix)
                    SubtitleSidecarCandidate(
                        path = fullPath,
                        fileName = name,
                        extension = ext,
                        languageCode = rawSuffix.lowercase(Locale.US),
                        displayLabel = "$label (${ext.uppercase(Locale.US)})",
                        isExactMatch = false
                    )
                }
                else -> null
            }
        }.sortedWith(
            compareBy<SubtitleSidecarCandidate>(
                { if (it.isExactMatch) 0 else 1 },
                { EXTENSION_PRIORITY[it.extension] ?: 99 },
                { it.languageCode ?: "" },
                { it.fileName.lowercase(Locale.US) }
            )
        )
    }

    fun parseLanguageLabel(suffix: String): String {
        val cleaned = suffix.trim()
        if (cleaned.isEmpty()) return "Unknown"
        val primary = cleaned.substringBefore('-').substringBefore('_').lowercase(Locale.US)
        KNOWN_LANGUAGES[primary]?.let { return it }
        return cleaned.replaceFirstChar { ch ->
            if (ch.isLowerCase()) ch.titlecase(Locale.US) else ch.toString()
        }
    }
}
