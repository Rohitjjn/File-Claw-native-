package com.example.core.format

import kotlin.math.abs

/** Validates the renderer's preflight before handing DOCX HTML to Android PrintManager. */
object DocxPrintLayoutPolicy {
    private const val UNIT_SCALE_TOLERANCE = 0.01

    fun isReadyForPrint(
        scale: Double,
        viewportWidth: Double,
        rootWidth: Double,
        pageWidth: Double,
        transform: String
    ): Boolean {
        if (!listOf(scale, viewportWidth, rootWidth, pageWidth).all { it.isFinite() }) return false
        if (abs(scale - 1.0) > UNIT_SCALE_TOLERANCE) return false
        // PrintManager lays the isolated renderer out for the selected paper size. Its root/page
        // widths are not expected to equal or exceed the phone-sized WebView viewport.
        if (viewportWidth <= 0.0 || rootWidth <= 0.0 || pageWidth <= 0.0) return false
        return transform == "none"
    }
}
