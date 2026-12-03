package com.example.ui.preview.pdf

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.example.core.format.PdfRotationPolicy
import com.example.ui.preview.chrome.DocumentFastScroller

/**
 * Google-Drive-style continuous right-edge fast scroller for multi-page PDFs.
 * Scrolls live as the user drags and remains at the exact released vertical offset.
 */
@Composable
internal fun PdfPageScrubber(
    currentPage: Int,
    pageCount: Int,
    scrollFraction: Float = PdfRotationPolicy.fractionForPage(currentPage, pageCount.coerceAtLeast(1)),
    onScrubFraction: ((Float) -> Unit)? = null,
    onJumpRequest: (Int) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val safePageCount = pageCount.coerceAtLeast(1)
    DocumentFastScroller(
        scrollFraction = scrollFraction,
        currentPage = currentPage,
        pageCount = safePageCount,
        onScrubFraction = { fraction ->
            if (onScrubFraction != null) {
                onScrubFraction(fraction)
            } else if (safePageCount > 1) {
                onJumpRequest(PdfRotationPolicy.pageFromFraction(fraction, safePageCount))
            }
        },
        testTag = "pdf_page_scrubber",
        showApproximateTotal = false,
        modifier = modifier
    )
}
