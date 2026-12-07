package com.example.core.format

/**
 * Memory- and format-aware routing & resource budget policy for presentation files
 * (`.pptx`, `.pptm`, `.ppsx`, `.potx`, `.potm`, `.odp`, `.otp`, `.ppt`).
 *
 * Pure Kotlin: keeps unit tests fast and enforces hard safety ceilings for low-RAM devices
 * and very large decks so WebView never receives huge multi-MB Base64 strings.
 */
object PptxPreviewPolicy {

    const val STANDARD_WEB_STREAM_LIMIT_BYTES = 18L * 1024L * 1024L
    const val LOW_RAM_WEB_STREAM_LIMIT_BYTES = 6L * 1024L * 1024L
    const val LOW_RAM_MEMORY_CLASS_MB = 192
    const val HARD_SLIDE_LIMIT = 200
    const val LOW_RAM_SLIDE_LIMIT = 120
    const val MAX_PPT_STREAM_BYTES = 24 * 1024 * 1024

    val OOXML_PRESENTATION_EXTENSIONS = setOf("pptx", "pptm", "ppsx", "potx", "potm")
    val ODF_PRESENTATION_EXTENSIONS = setOf("odp", "otp")
    val LEGACY_PRESENTATION_EXTENSIONS = setOf("ppt")
    val ALL_PRESENTATION_EXTENSIONS =
        OOXML_PRESENTATION_EXTENSIONS + ODF_PRESENTATION_EXTENSIONS + LEGACY_PRESENTATION_EXTENSIONS

    enum class RenderEngine {
        /** Stream raw bytes over WebViewAssetLoader directly to pptx_editor.html (no Base64). */
        WEB_STREAM,
        /** Native Jetpack Compose slide cards extracted safely with bounded memory. */
        NATIVE_DECK
    }

    data class Budget(
        val engine: RenderEngine,
        val isLowRamProfile: Boolean,
        val maxSlides: Int,
        val maxExtractBytes: Int,
        val optimizationReason: String? = null
    )

    fun isPresentationExtension(extension: String): Boolean =
        extension.lowercase().trim().removePrefix(".") in ALL_PRESENTATION_EXTENSIONS

    fun isOoxmlPresentation(extension: String): Boolean =
        extension.lowercase().trim().removePrefix(".") in OOXML_PRESENTATION_EXTENSIONS

    fun selectBudget(
        extension: String,
        fileBytes: Long,
        memoryClassMb: Int = 256,
        isLowRamDevice: Boolean = false,
        webViewProcessFailed: Boolean = false
    ): Budget {
        val ext = extension.lowercase().trim().removePrefix(".")
        val lowRam = isLowRamDevice || memoryClassMb in 1..LOW_RAM_MEMORY_CLASS_MB
        val maxSlides = if (lowRam) LOW_RAM_SLIDE_LIMIT else HARD_SLIDE_LIMIT
        val maxExtractBytes = if (lowRam) 8 * 1024 * 1024 else 20 * 1024 * 1024

        if (ext in ODF_PRESENTATION_EXTENSIONS || ext in LEGACY_PRESENTATION_EXTENSIONS) {
            return Budget(
                engine = RenderEngine.NATIVE_DECK,
                isLowRamProfile = lowRam,
                maxSlides = maxSlides,
                maxExtractBytes = maxExtractBytes,
                optimizationReason = if (ext == "ppt") {
                    "Legacy binary PowerPoint (.ppt) rendered natively for fast, low-memory viewing."
                } else {
                    "OpenDocument Presentation (.odp) rendered natively with speaker notes."
                }
            )
        }

        if (webViewProcessFailed) {
            return Budget(
                engine = RenderEngine.NATIVE_DECK,
                isLowRamProfile = lowRam,
                maxSlides = maxSlides,
                maxExtractBytes = maxExtractBytes,
                optimizationReason = "Switched to lightweight native slide view to preserve memory."
            )
        }

        val webLimit = if (lowRam) LOW_RAM_WEB_STREAM_LIMIT_BYTES else STANDARD_WEB_STREAM_LIMIT_BYTES
        return if (fileBytes in 1L..webLimit) {
            Budget(
                engine = RenderEngine.WEB_STREAM,
                isLowRamProfile = lowRam,
                maxSlides = maxSlides,
                maxExtractBytes = maxExtractBytes,
                optimizationReason = null
            )
        } else {
            val mb = (fileBytes / (1024.0 * 1024.0)).let { String.format("%.1f", it) }
            Budget(
                engine = RenderEngine.NATIVE_DECK,
                isLowRamProfile = lowRam,
                maxSlides = maxSlides,
                maxExtractBytes = maxExtractBytes,
                optimizationReason = "Large presentation ($mb MB): opened in fast memory-safe slide mode."
            )
        }
    }
}
