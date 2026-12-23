package com.example.core.filemanager

import android.content.ContextWrapper
import android.provider.MediaStore
import androidx.paging.PagingSource
import com.example.core.format.PdfDoubleTapStateMachine
import com.example.core.format.PdfFallbackBitmapPolicy
import com.example.core.format.PdfPrintAuthPolicy
import com.example.core.format.PdfPrintDecision
import com.example.core.format.PdfZoomPolicy
import com.example.data.filemanager.CategoryArrivalFirstSeenIndex
import com.example.data.filemanager.CategoryArrivalSortPolicy
import com.example.data.filemanager.MediaStoreEntriesPagingSource
import com.example.data.filemanager.MediaStorePagingTarget
import com.example.data.filemanager.MediaStoreQueryBuilder
import com.example.ui.filemanager.FileManagerCategory
import com.example.ui.filemanager.FileSortOption
import com.example.ui.filemanager.MediaEntry
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class Round14FeaturesTest {

    @Rule
    @JvmField
    val tempFolder = TemporaryFolder()

    @After
    fun tearDown() {
        PdfPrintAuthPolicy.clearSession()
    }

    @Test
    fun `Package A - CategoryArrivalSortPolicy and FirstSeenIndex rank newly added files first without distorting baseline`() = runBlocking {
        // Baseline MediaStoreQueryBuilder contract remains DATE_MODIFIED DESC
        assertEquals(
            MediaStore.MediaColumns.DATE_MODIFIED to false,
            MediaStoreQueryBuilder.resolveSortColumnAndDirection(FileSortOption.DATE_DESC)
        )
        assertEquals(
            MediaStore.MediaColumns.DATE_MODIFIED to false,
            CategoryArrivalSortPolicy.resolveCategorySqlSort(FileSortOption.DATE_DESC, useArrivalOrdering = true)
        )
        assertEquals(
            MediaStore.MediaColumns.DATE_MODIFIED to false,
            CategoryArrivalSortPolicy.resolveCategorySqlSort(FileSortOption.DATE_DESC, useArrivalOrdering = false)
        )

        val index = CategoryArrivalFirstSeenIndex(maxEntries = 100)
        val oldDoc = MediaEntry(
            id = 1L,
            name = "old_report.pdf",
            path = "/storage/emulated/0/Download/old_report.pdf",
            contentUri = "content://media/external/file/1",
            size = 100L,
            dateModified = 2_000L,
            dateAdded = 2_000L
        )
        val olderDoc = MediaEntry(
            id = 2L,
            name = "older_notes.pdf",
            path = "/storage/emulated/0/Download/older_notes.pdf",
            contentUri = "content://media/external/file/2",
            size = 100L,
            dateModified = 1_000L,
            dateAdded = 1_000L
        )
        val baselineTs = index.recordAndResolve("DOCUMENTS", listOf(oldDoc, olderDoc), nowMs = 99_000L)
        assertEquals(2_000L, baselineTs[oldDoc.path])
        assertEquals(1_000L, baselineTs[olderDoc.path])
        assertTrue(index.isBaselineRecorded("DOCUMENTS"))

        // Post-baseline newly discovered extracted file with stale zip mtime (500L)
        val extractedStaleMtime = MediaEntry(
            id = 3L,
            name = "extracted_receipt.pdf",
            path = "/storage/emulated/0/Download/extracted_receipt.pdf",
            contentUri = "content://media/external/file/3",
            size = 300L,
            dateModified = 500L,
            dateAdded = 500L
        )
        val afterTs = index.recordAndResolve(
            "DOCUMENTS",
            listOf(oldDoc, olderDoc, extractedStaleMtime),
            nowMs = 100_000L
        )
        assertEquals(100_000L, afterTs[extractedStaleMtime.path])

        // Snapshot restore keeps persisted arrival timestamps across restarts
        val restored = CategoryArrivalFirstSeenIndex(maxEntries = 100)
        restored.restoreSnapshot("DOCUMENTS", index.snapshotCategory("DOCUMENTS"), baselineDone = true)
        assertEquals(100_000L, restored.snapshotCategory("DOCUMENTS")[extractedStaleMtime.path])

        val dummyContext = ContextWrapper(null)
        val seed = listOf(olderDoc, oldDoc, extractedStaleMtime)

        // Round 29: Even if legacy useArrivalOrdering=true is passed, Date ↓ strictly uses actual modified date
        val arrivalFallbackPaging = MediaStoreEntriesPagingSource(
            context = dummyContext,
            target = MediaStorePagingTarget.Category(FileManagerCategory.DOCUMENTS),
            sortOption = FileSortOption.DATE_DESC,
            useArrivalOrdering = true,
            firstSeenTimestampProvider = { list -> restored.recordAndResolve("DOCUMENTS", list, nowMs = 100_000L) },
            fallbackProvider = { seed },
            pageQueryOverride = { _, _ ->
                MediaStoreEntriesPagingSource.PageQueryResult(entries = emptyList(), cursorRowCount = 0)
            }
        )
        val arrivalPage = arrivalFallbackPaging.load(
            PagingSource.LoadParams.Refresh(key = null, loadSize = 120, placeholdersEnabled = false)
        ) as PagingSource.LoadResult.Page
        assertEquals(
            listOf("old_report.pdf", "older_notes.pdf", "extracted_receipt.pdf"),
            arrivalPage.data.map { it.name }
        )

        val strictMtimePaging = MediaStoreEntriesPagingSource(
            context = dummyContext,
            target = MediaStorePagingTarget.Category(FileManagerCategory.DOCUMENTS),
            sortOption = FileSortOption.DATE_DESC,
            useArrivalOrdering = false,
            firstSeenTimestampProvider = null,
            pageQueryOverride = { _, spec ->
                val sqlSorted = seed.sortedWith(
                    compareByDescending<MediaEntry> { it.dateModified }
                        .thenByDescending { it.dateAdded }
                        .thenByDescending { it.id }
                )
                assertEquals(MediaStore.MediaColumns.DATE_MODIFIED, spec.sortColumn)
                MediaStoreEntriesPagingSource.PageQueryResult(entries = sqlSorted, cursorRowCount = sqlSorted.size)
            }
        )
        val strictPage = strictMtimePaging.load(
            PagingSource.LoadParams.Refresh(key = null, loadSize = 120, placeholdersEnabled = false)
        ) as PagingSource.LoadResult.Page
        assertEquals(
            listOf("old_report.pdf", "older_notes.pdf", "extracted_receipt.pdf"),
            strictPage.data.map { it.name }
        )
    }

    @Test
    fun `Package B - PdfDoubleTapStateMachine zooms cleanly on first tap and resets across document swaps`() {
        val stateMachine = PdfDoubleTapStateMachine("docA.pdf")
        assertFalse(stateMachine.snapshot().isReadyForDoubleTap)
        assertNull(stateMachine.planDoubleTap(jsViewportScale = null, nativeWebViewScale = null, displayDensity = 3f))

        stateMachine.onPageFinished(initialScale = PdfZoomPolicy.DEFAULT_ZOOM)
        assertTrue(stateMachine.snapshot().isReadyForDoubleTap)

        val firstTapPlan = stateMachine.planDoubleTap(
            jsViewportScale = null,
            nativeWebViewScale = 3.0f,
            displayDensity = 3.0f
        )
        assertNotNull(firstTapPlan)
        assertEquals(1.0f, firstTapPlan!!.startScale, 0.001f)
        assertEquals(PdfZoomPolicy.DOUBLE_TAP_ZOOM, firstTapPlan.targetScale, 0.001f)
        assertTrue(firstTapPlan.isZoomIn)

        stateMachine.completeDoubleTap(PdfZoomPolicy.DOUBLE_TAP_ZOOM)
        assertEquals(PdfZoomPolicy.DOUBLE_TAP_ZOOM, stateMachine.snapshot().currentScale, 0.001f)

        val secondTapPlan = stateMachine.planDoubleTap(
            jsViewportScale = PdfZoomPolicy.DOUBLE_TAP_ZOOM,
            nativeWebViewScale = 12.0f,
            displayDensity = 3.0f
        )
        assertNotNull(secondTapPlan)
        assertEquals(PdfZoomPolicy.DEFAULT_ZOOM, secondTapPlan!!.targetScale, 0.001f)
        assertFalse(secondTapPlan.isZoomIn)
        stateMachine.completeDoubleTap(PdfZoomPolicy.DEFAULT_ZOOM)

        // Pinch zoom updates current scale cleanly
        stateMachine.onScaleUpdated(2.5f)
        val pinchThenTap = stateMachine.planDoubleTap(jsViewportScale = null, nativeWebViewScale = null, displayDensity = 3f)
        assertEquals(2.5f, pinchThenTap!!.startScale, 0.001f)
        assertEquals(PdfZoomPolicy.DEFAULT_ZOOM, pinchThenTap.targetScale, 0.001f)

        // Document swap resets state cleanly
        stateMachine.reset("docB.pdf")
        val resetSnap = stateMachine.snapshot()
        assertEquals("docB.pdf", resetSnap.documentKey)
        assertFalse(resetSnap.isReadyForDoubleTap)
        assertFalse(resetSnap.isAnimating)
        assertEquals(PdfZoomPolicy.DEFAULT_ZOOM, resetSnap.currentScale, 0.001f)
    }

    @Test
    fun `Package C - PdfFallbackBitmapPolicy caps scanned page bitmaps within 32MP and 32MB and search html configures scanned rescue`() {
        val (w1, h1) = PdfFallbackBitmapPolicy.computeSafeDimensions(
            orientedWidth = 4960,
            orientedHeight = 7015,
            maxRenderWidthPx = 1440
        )
        val pixels1 = w1.toLong() * h1.toLong()
        assertTrue("Expected pixels <= 32MP, got $pixels1", pixels1 <= PdfFallbackBitmapPolicy.MAX_PIXELS)
        assertTrue(
            "Expected RGBA bytes <= 32MB, got ${pixels1 * 4L}",
            pixels1 * PdfFallbackBitmapPolicy.ARGB_8888_BYTES_PER_PIXEL <= PdfFallbackBitmapPolicy.MAX_BYTES
        )

        val (w2, h2) = PdfFallbackBitmapPolicy.computeSafeDimensions(
            orientedWidth = 10000,
            orientedHeight = 14000,
            maxRenderWidthPx = 2000
        )
        val pixels2 = w2.toLong() * h2.toLong()
        assertTrue(pixels2 * 4L <= PdfFallbackBitmapPolicy.MAX_BYTES)
        assertTrue(w2 >= 64 && h2 >= 64)

        val searchHtmlCandidates = listOf(
            File("src/main/assets/pdfjs/search.html"),
            File("app/src/main/assets/pdfjs/search.html")
        )
        val searchHtmlFile = searchHtmlCandidates.firstOrNull { it.isFile }
        assertNotNull("Expected search.html asset in module", searchHtmlFile)
        val html = searchHtmlFile!!.readText()
        assertTrue("Expected maxImageSize: -1 for large scanned PDFs", html.contains("maxImageSize: -1"))
        assertTrue("Expected bounded JS canvas pixel budget", html.contains("maxPagePixelBudget = 6.0e6"))
        assertTrue("Expected 1x half-scale retry flag", html.contains("retriedHalfScale"))
        assertTrue("Expected JS-to-Android page render failure bridge", html.contains("onPdfPageRenderFailed"))
        assertTrue("Expected PDF.js password verifier entry", html.contains("verifyPdfPassword"))
    }

    @Test
    fun `Package D - PdfPrintAuthPolicy gates encrypted PDFs and remembers unlocks for current file snapshot`() {
        PdfPrintAuthPolicy.clearSession()

        val plainPdf = tempFolder.newFile("plain.pdf").apply {
            writeText(
                "%PDF-1.4\n1 0 obj<<>>endobj\n(Do not /Encrypt this body text)\ntrailer<< /Root 1 0 R >>\n%%EOF\n"
            )
        }
        assertFalse(PdfPrintAuthPolicy.isPdfEncrypted(plainPdf))
        assertEquals(PdfPrintDecision.ALLOW_DIRECT, PdfPrintAuthPolicy.resolvePrintDecision(plainPdf))

        val encryptedTrailerPdf = tempFolder.newFile("locked.pdf").apply {
            writeText(
                "%PDF-1.4\n1 0 obj<<>>endobj\ntrailer<< /Root 1 0 R /Encrypt 5 0 R >>\n%%EOF\n"
            )
        }
        assertTrue(PdfPrintAuthPolicy.isPdfEncrypted(encryptedTrailerPdf))
        assertEquals(PdfPrintDecision.REQUIRE_PASSWORD, PdfPrintAuthPolicy.resolvePrintDecision(encryptedTrailerPdf))

        // Unlocking in session skips re-prompting for the exact file snapshot
        PdfPrintAuthPolicy.markUnlocked(encryptedTrailerPdf)
        assertTrue(PdfPrintAuthPolicy.isUnlockedInSession(encryptedTrailerPdf))
        assertEquals(PdfPrintDecision.ALLOW_DIRECT, PdfPrintAuthPolicy.resolvePrintDecision(encryptedTrailerPdf))

        // File content/size change invalidates the cached session unlock
        encryptedTrailerPdf.writeText(
            "%PDF-1.4\n1 0 obj<<>>endobj\n% updated\ntrailer<< /Root 1 0 R /Encrypt << /V 2 >> >>\n%%EOF\n"
        )
        assertFalse(PdfPrintAuthPolicy.isUnlockedInSession(encryptedTrailerPdf))
        assertEquals(PdfPrintDecision.REQUIRE_PASSWORD, PdfPrintAuthPolicy.resolvePrintDecision(encryptedTrailerPdf))
    }
}
