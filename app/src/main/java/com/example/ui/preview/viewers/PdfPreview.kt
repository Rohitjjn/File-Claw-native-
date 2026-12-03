package com.example.ui.preview.viewers

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.example.data.RecentFileEntity
import com.example.ui.preview.pdf.PdfPreviewScreen

/** Thin delegator preserving the ui.preview.viewers entry point while delegating to ui.preview.pdf. */
@Composable
fun PdfPreview(
    fileEntity: RecentFileEntity,
    viewRotation: Int = 0,
    searchQuery: String = "",
    selectedMatchIndex: Int = 0,
    scrollToPage: Int?,
    scrollToken: Int = 0,
    topContentOffsetPx: Float = 0f,
    onScrollToPageHandled: () -> Unit,
    scrubberPage: Int = 1,
    scrubberPageCount: Int = 0,
    onScrubJump: (Int) -> Unit = {},
    onSearchSnapshot: (PdfSearchSnapshot, Boolean) -> Unit = { _, _ -> },
    onSearchError: (String) -> Unit = {},
    modifier: Modifier = Modifier,
    onSingleTap: () -> Unit = {},
    onPageChanged: (Int, Int) -> Unit = { _, _ -> },
    onBackClick: () -> Unit = {}
) {
    PdfPreviewScreen(
        fileEntity = fileEntity,
        viewRotation = viewRotation,
        searchQuery = searchQuery,
        selectedMatchIndex = selectedMatchIndex,
        scrollToPage = scrollToPage,
        scrollToken = scrollToken,
        topContentOffsetPx = topContentOffsetPx,
        onScrollToPageHandled = onScrollToPageHandled,
        scrubberPage = scrubberPage,
        scrubberPageCount = scrubberPageCount,
        onScrubJump = onScrubJump,
        onSearchSnapshot = onSearchSnapshot,
        onSearchError = onSearchError,
        modifier = modifier,
        onSingleTap = onSingleTap,
        onPageChanged = onPageChanged,
        onBackClick = onBackClick
    )
}
