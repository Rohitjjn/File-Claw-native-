package com.example.core.filemanager

import android.content.ContextWrapper
import android.provider.MediaStore
import androidx.paging.PagingSource
import com.example.data.filemanager.CategoryArrivalFirstSeenIndex
import com.example.data.filemanager.CategoryArrivalSortPolicy
import com.example.data.filemanager.MediaStoreEntriesPagingSource
import com.example.data.filemanager.MediaStorePageQuerySpec
import com.example.data.filemanager.MediaStorePagingTarget
import com.example.ui.filemanager.FileManagerCategory
import com.example.ui.filemanager.FileSortOption
import com.example.ui.filemanager.MediaEntry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Round15FeaturesTest {

    private fun buildMixedTimestampDataset(count: Int = 300): List<MediaEntry> {
        return (1..count).map { idx ->
            // Mix dateModified and dateAdded so DATE_MODIFIED order != DATE_ADDED order,
            // and include ties in dateModified broken by dateAdded and _id.
            val mtime = when {
                idx % 7 == 0 -> 500_000L
                else -> ((idx * 37) % count) * 1_000L + 10_000L
            }
            val added = ((count - idx) * 53 % count) * 1_000L + 20_000L
            MediaEntry(
                id = idx.toLong(),
                name = "file_${idx.toString().padStart(3, '0')}.pdf",
                path = "/storage/emulated/0/Download/file_$idx.pdf",
                contentUri = "content://media/external/file/$idx",
                size = (idx * 128L),
                dateModified = mtime,
                dateAdded = added
            )
        }
    }

    private fun simulateSqlQuery(
        dataset: List<MediaEntry>,
        spec: MediaStorePageQuerySpec
    ): MediaStoreEntriesPagingSource.PageQueryResult {
        val comparator = when (spec.sortColumn) {
            MediaStore.MediaColumns.DATE_ADDED -> {
                if (spec.ascending) {
                    compareBy<MediaEntry>({ it.dateAdded }, { it.dateModified }, { it.id })
                } else {
                    compareByDescending<MediaEntry> { it.dateAdded }
                        .thenByDescending { it.dateModified }
                        .thenByDescending { it.id }
                }
            }
            MediaStore.MediaColumns.DATE_MODIFIED -> {
                if (spec.ascending) {
                    compareBy<MediaEntry>({ it.dateModified }, { it.dateAdded }, { it.id })
                } else {
                    compareByDescending<MediaEntry> { it.dateModified }
                        .thenByDescending { it.dateAdded }
                        .thenByDescending { it.id }
                }
            }
            else -> compareBy<MediaEntry> { it.id }
        }
        val sorted = dataset.sortedWith(comparator)
        val slice = sorted.drop(spec.offset).take(spec.limit)
        return MediaStoreEntriesPagingSource.PageQueryResult(
            entries = slice,
            cursorRowCount = slice.size
        )
    }

    @Test
    fun `Package A - 300-row multi-page DATE_DESC default uses strict Date modified without per-page re-sort inversions`() = runBlocking {
        assertEquals(
            MediaStore.MediaColumns.DATE_MODIFIED to false,
            CategoryArrivalSortPolicy.resolveCategorySqlSort(FileSortOption.DATE_DESC, useArrivalOrdering = false)
        )

        val dataset = buildMixedTimestampDataset(300)
        val firstSeenIndex = CategoryArrivalFirstSeenIndex(maxEntries = 1000)
        val dummyContext = ContextWrapper(null)
        val observedSpecs = mutableListOf<MediaStorePageQuerySpec>()

        // Construct with default useArrivalOrdering (must default to false = strict Date modified)
        val pagingSource = MediaStoreEntriesPagingSource(
            context = dummyContext,
            target = MediaStorePagingTarget.Category(FileManagerCategory.DOCUMENTS),
            sortOption = FileSortOption.DATE_DESC,
            firstSeenTimestampProvider = { rows -> firstSeenIndex.recordAndResolve("DOCUMENTS", rows, nowMs = 999_999_999L) },
            pageQueryOverride = { _, spec ->
                observedSpecs.add(spec)
                simulateSqlQuery(dataset, spec)
            }
        )

        val res1 = pagingSource.load(
            PagingSource.LoadParams.Refresh(key = null, loadSize = 120, placeholdersEnabled = false)
        )
        assertTrue("Expected Page 1 to succeed, got $res1", res1 is PagingSource.LoadResult.Page)
        val page1 = res1 as PagingSource.LoadResult.Page

        val res2 = pagingSource.load(
            PagingSource.LoadParams.Append(key = page1.nextKey!!, loadSize = 120, placeholdersEnabled = false)
        )
        assertTrue("Expected Page 2 to succeed, got $res2", res2 is PagingSource.LoadResult.Page)
        val page2 = res2 as PagingSource.LoadResult.Page

        val res3 = pagingSource.load(
            PagingSource.LoadParams.Append(key = page2.nextKey!!, loadSize = 120, placeholdersEnabled = false)
        )
        assertTrue("Expected Page 3 to succeed, got $res3", res3 is PagingSource.LoadResult.Page)
        val page3 = res3 as PagingSource.LoadResult.Page

        assertTrue(observedSpecs.all { it.sortColumn == MediaStore.MediaColumns.DATE_MODIFIED && !it.ascending })

        assertEquals(120, page1.data.size)
        assertEquals(120, page2.data.size)
        assertEquals(60, page3.data.size)
        assertEquals(null, page3.nextKey)

        val combined = page1.data + page2.data + page3.data
        val expectedStrictOrder = dataset.sortedWith(
            compareByDescending<MediaEntry> { it.dateModified }
                .thenByDescending { it.dateAdded }
                .thenByDescending { it.id }
        )

        assertEquals(
            expectedStrictOrder.map { Triple(it.id, it.dateModified, it.dateAdded) },
            combined.map { Triple(it.id, it.dateModified, it.dateAdded) }
        )
    }

    @Test
    fun `Package A - 300-row multi-page legacy arrival=true still enforces strict SQL DATE_MODIFIED DESC`() = runBlocking {
        val dataset = buildMixedTimestampDataset(300)
        val firstSeenIndex = CategoryArrivalFirstSeenIndex(maxEntries = 1000)
        val dummyContext = ContextWrapper(null)

        val pagingSource = MediaStoreEntriesPagingSource(
            context = dummyContext,
            target = MediaStorePagingTarget.Category(FileManagerCategory.DOCUMENTS),
            sortOption = FileSortOption.DATE_DESC,
            useArrivalOrdering = true,
            firstSeenTimestampProvider = { rows -> firstSeenIndex.recordAndResolve("DOCUMENTS", rows, nowMs = 999_999_999L) },
            pageQueryOverride = { _, spec ->
                assertEquals(MediaStore.MediaColumns.DATE_MODIFIED, spec.sortColumn)
                assertFalse(spec.ascending)
                simulateSqlQuery(dataset, spec)
            }
        )

        val page1 = pagingSource.load(PagingSource.LoadParams.Refresh(key = null, loadSize = 120, placeholdersEnabled = false)) as PagingSource.LoadResult.Page
        val page2 = pagingSource.load(PagingSource.LoadParams.Append(key = page1.nextKey!!, loadSize = 120, placeholdersEnabled = false)) as PagingSource.LoadResult.Page
        val page3 = pagingSource.load(PagingSource.LoadParams.Append(key = page2.nextKey!!, loadSize = 120, placeholdersEnabled = false)) as PagingSource.LoadResult.Page

        val combined = page1.data + page2.data + page3.data
        val expectedModifiedOrder = dataset.sortedWith(
            compareByDescending<MediaEntry> { it.dateModified }
                .thenByDescending { it.dateAdded }
                .thenByDescending { it.id }
        )
        assertEquals(
            expectedModifiedOrder.map { Triple(it.id, it.dateModified, it.dateAdded) },
            combined.map { Triple(it.id, it.dateModified, it.dateAdded) }
        )
    }

    @Test
    fun `Package A - strict Date modified SQL clause and FolderBrowserSortPolicy inheritance`() {
        assertEquals(
            MediaStore.MediaColumns.DATE_MODIFIED to false,
            CategoryArrivalSortPolicy.resolveCategorySqlSort(FileSortOption.DATE_DESC, useArrivalOrdering = false)
        )
        assertEquals(
            MediaStore.MediaColumns.DATE_MODIFIED to false,
            CategoryArrivalSortPolicy.resolveCategorySqlSort(FileSortOption.DATE_DESC, useArrivalOrdering = true)
        )
        assertEquals(
            MediaStore.MediaColumns.DATE_MODIFIED to true,
            CategoryArrivalSortPolicy.resolveCategorySqlSort(FileSortOption.DATE_ASC, useArrivalOrdering = true)
        )
        assertEquals(
            "${MediaStore.MediaColumns.DATE_MODIFIED} DESC, ${MediaStore.MediaColumns._ID} DESC",
            CategoryArrivalSortPolicy.buildStrictDateModifiedSqlSortClause(ascending = false)
        )
        assertEquals(
            "${MediaStore.MediaColumns.DATE_MODIFIED} ASC, ${MediaStore.MediaColumns._ID} ASC",
            CategoryArrivalSortPolicy.buildStrictDateModifiedSqlSortClause(ascending = true)
        )
        assertEquals(
            "${MediaStore.MediaColumns.DATE_ADDED} DESC, ${MediaStore.MediaColumns.DATE_MODIFIED} DESC, ${MediaStore.MediaColumns._ID} DESC",
            CategoryArrivalSortPolicy.buildArrivalSqlSortClause()
        )

        // Old v1 keys defaulted true; v2 pref key cleanly migrates users to false default
        for (cat in FileManagerCategory.entries) {
            assertTrue(FileManagerRepository.categoryArrivalPrefKey(cat).startsWith("fm_category_arrival_v2_"))
        }

        val categorySorts = mapOf(
            FileManagerCategory.DOCUMENTS to FileSortOption.DATE_DESC,
            FileManagerCategory.VIDEOS to FileSortOption.SIZE_DESC
        )
        // Plain folder browser uses folderSortOption unchanged
        assertEquals(
            FileSortOption.NAME_ASC,
            com.example.ui.filemanager.FolderBrowserSortPolicy.resolveEffectiveSort(
                inheritedCategory = null,
                folderSortOption = FileSortOption.NAME_ASC,
                categorySortOptions = categorySorts
            )
        )
        // Drilled-down from category inherits category sort
        assertEquals(
            FileSortOption.DATE_DESC,
            com.example.ui.filemanager.FolderBrowserSortPolicy.resolveEffectiveSort(
                inheritedCategory = FileManagerCategory.DOCUMENTS,
                folderSortOption = FileSortOption.NAME_ASC,
                categorySortOptions = categorySorts
            )
        )
        assertEquals(
            FileSortOption.SIZE_DESC,
            com.example.ui.filemanager.FolderBrowserSortPolicy.resolveEffectiveSort(
                inheritedCategory = FileManagerCategory.VIDEOS,
                folderSortOption = FileSortOption.NAME_ASC,
                categorySortOptions = categorySorts
            )
        )

        val folderStack = listOf(
            com.example.ui.filemanager.FileManagerRoute.Dashboard,
            com.example.ui.filemanager.FileManagerRoute.CategoryList(FileManagerCategory.DOCUMENTS),
            com.example.ui.filemanager.FileManagerRoute.FolderBrowser(
                path = "/storage/emulated/0/Download",
                title = "Download",
                inheritedCategory = FileManagerCategory.DOCUMENTS
            )
        )
        val roundTripped = com.example.ui.filemanager.FileManagerRouteStackSerializer.fromJson(
            com.example.ui.filemanager.FileManagerRouteStackSerializer.toJson(folderStack)
        )
        assertEquals(folderStack, roundTripped)

        val crumbPopped = com.example.ui.filemanager.resolveBreadcrumbPopStack(
            currentStack = folderStack,
            targetPath = "/storage/emulated/0",
            targetTitle = "Internal Storage"
        )
        val lastFolder = crumbPopped.last() as com.example.ui.filemanager.FileManagerRoute.FolderBrowser
        assertEquals(FileManagerCategory.DOCUMENTS, lastFolder.inheritedCategory)
    }

    @Test
    fun `Package B - PdfRenderRoutePolicy boundary tests and search html scanned optimizations`() {
        // Empty stays on PDF_JS
        assertEquals(
            com.example.core.format.PdfRenderRoute.PDF_JS,
            com.example.core.format.PdfRenderRoutePolicy.decideRoute(emptyList())
        )

        // Normal A4 @ 3x DPR (~4.51 MP) stays on PDF_JS
        val a4x3 = com.example.core.format.PdfPagePixelSize(widthPx = 1785, heightPx = 2526)
        assertEquals(
            com.example.core.format.PdfRenderRoute.PDF_JS,
            com.example.core.format.PdfRenderRoutePolicy.decideRoute(listOf(a4x3, a4x3, a4x3))
        )

        // Exact 12_000_000 px boundary stays on PDF_JS (must be strictly > 12 MP)
        val exact12Mp = com.example.core.format.PdfPagePixelSize(widthPx = 3000, heightPx = 4000)
        assertEquals(12_000_000L, exact12Mp.areaPx)
        assertEquals(
            com.example.core.format.PdfRenderRoute.PDF_JS,
            com.example.core.format.PdfRenderRoutePolicy.decideRoute(listOf(exact12Mp, exact12Mp))
        )

        // Just above 12 MP routes to NATIVE_FALLBACK unless encrypted
        val over12Mp = com.example.core.format.PdfPagePixelSize(widthPx = 3001, heightPx = 4000)
        assertEquals(
            com.example.core.format.PdfRenderRoute.NATIVE_FALLBACK,
            com.example.core.format.PdfRenderRoutePolicy.decideRoute(listOf(over12Mp, over12Mp))
        )
        // Encrypted giant PDFs cannot use Android PdfRenderer; stay on PDF_JS for password prompt
        assertEquals(
            com.example.core.format.PdfRenderRoute.PDF_JS,
            com.example.core.format.PdfRenderRoutePolicy.decideRoute(listOf(over12Mp, over12Mp), isEncrypted = true)
        )

        // Median of 3 pages: 1 giant outlier + 2 normal pages -> median is normal -> PDF_JS
        val hugeCover = com.example.core.format.PdfPagePixelSize(widthPx = 4000, heightPx = 5000)
        assertEquals(
            com.example.core.format.PdfRenderRoute.PDF_JS,
            com.example.core.format.PdfRenderRoutePolicy.decideRoute(listOf(hugeCover, a4x3, a4x3))
        )
        // 2 giant + 1 normal -> median is giant -> NATIVE_FALLBACK
        assertEquals(
            com.example.core.format.PdfRenderRoute.NATIVE_FALLBACK,
            com.example.core.format.PdfRenderRoutePolicy.decideRoute(listOf(a4x3, hugeCover, hugeCover))
        )

        // 2-page even median check: average of (4.51M + 20M) / 2 = 12.25M > 12M -> NATIVE_FALLBACK
        assertEquals(
            com.example.core.format.PdfRenderRoute.NATIVE_FALLBACK,
            com.example.core.format.PdfRenderRoutePolicy.decideRoute(listOf(a4x3, hugeCover))
        )

        // Verify search.html keeps Round 14 caps + adds Round 15 Package B behaviors
        val searchHtmlFile = listOf(
            java.io.File("src/main/assets/pdfjs/search.html"),
            java.io.File("app/src/main/assets/pdfjs/search.html")
        ).first { it.isFile }
        val html = searchHtmlFile.readText()
        assertFalse(html.contains("fastPassPixelBudget"))
        assertFalse(html.contains("needsUpgradePass"))
        assertTrue(html.contains("maxConcurrentRenders = 2"))
        assertTrue(html.contains("window.trimPdfMemory"))
        assertTrue(html.contains("pdfWorker.destroy()"))
    }

    @Test
    fun `Package C - PdfPrintFlattenPolicy decision table, DPI and 8_5MP caps, temp file cleanup, and session password cache`() {
        assertEquals(
            com.example.core.format.PdfPrintPath.FLATTEN_REQUIRED,
            com.example.core.format.PdfPrintFlattenPolicy.decidePrintPath(isEncrypted = true)
        )
        assertEquals(
            com.example.core.format.PdfPrintPath.DIRECT,
            com.example.core.format.PdfPrintFlattenPolicy.decidePrintPath(isEncrypted = false)
        )

        // US Letter (612 x 792 pt) at 250 DPI => 2125 x 2750 = 5,843,750 px (< 8.5 MP)
        val letterSize = com.example.core.format.PdfPrintFlattenPolicy.computePrintBitmapSize(612.0, 792.0)
        assertEquals(2125, letterSize.widthPx)
        assertEquals(2750, letterSize.heightPx)
        assertTrue(letterSize.areaPx <= com.example.core.format.PdfPrintFlattenPolicy.MAX_PRINT_PAGE_PIXELS)

        // Giant poster (2400 x 3200 pt) gets clamped strictly <= 8.5 MP and <= 4096 px
        val giantSize = com.example.core.format.PdfPrintFlattenPolicy.computePrintBitmapSize(2400.0, 3200.0)
        assertTrue("Expected <= 8.5 MP, was ${giantSize.areaPx}", giantSize.areaPx <= 8_500_000L)
        assertTrue(giantSize.widthPx <= 4096 && giantSize.heightPx <= 4096)

        // Temp file naming & cleanup
        val tempRoot = kotlin.io.path.createTempDirectory("print_policy_test").toFile()
        try {
            val outFile = com.example.core.format.PdfPrintFlattenPolicy.buildTempPrintFile(
                tempRoot,
                "My Secret Report (2026)!.pdf"
            )
            assertEquals("print", outFile.parentFile?.name)
            assertTrue(outFile.name.endsWith("-print.pdf"))
            outFile.parentFile?.mkdirs()
            outFile.writeText("flattened")
            assertTrue(outFile.exists())
            assertTrue(com.example.core.format.PdfPrintFlattenPolicy.cleanupTempPrintFile(outFile))
            assertFalse(outFile.exists())

            val staleA = com.example.core.format.PdfPrintFlattenPolicy.buildTempPrintFile(tempRoot, "a.pdf")
            val staleB = com.example.core.format.PdfPrintFlattenPolicy.buildTempPrintFile(tempRoot, "b.pdf")
            staleA.writeText("1")
            staleB.writeText("2")
            com.example.core.format.PdfPrintFlattenPolicy.cleanupPrintCacheDir(tempRoot)
            assertFalse(staleA.exists())
            assertFalse(staleB.exists())

            // Session password caching on encrypted PDF
            com.example.core.format.PdfPrintAuthPolicy.clearSession()
            val encPdf = java.io.File(tempRoot, "locked.pdf")
            encPdf.writeText("%PDF-1.4\n/Encrypt << /V 2 >>")
            assertEquals(
                com.example.core.format.PdfPrintDecision.REQUIRE_PASSWORD,
                com.example.core.format.PdfPrintAuthPolicy.resolvePrintDecision(encPdf)
            )
            com.example.core.format.PdfPrintAuthPolicy.markUnlocked(encPdf, "s3cr3t!")
            assertEquals(
                com.example.core.format.PdfPrintDecision.ALLOW_DIRECT,
                com.example.core.format.PdfPrintAuthPolicy.resolvePrintDecision(encPdf)
            )
            assertEquals("s3cr3t!", com.example.core.format.PdfPrintAuthPolicy.getSessionPassword(encPdf))
            com.example.core.format.PdfPrintAuthPolicy.clearSession()
            assertEquals(null, com.example.core.format.PdfPrintAuthPolicy.getSessionPassword(encPdf))
        } finally {
            tempRoot.deleteRecursively()
        }

        val searchHtmlFile = listOf(
            java.io.File("src/main/assets/pdfjs/search.html"),
            java.io.File("app/src/main/assets/pdfjs/search.html")
        ).first { it.isFile }
        val html = searchHtmlFile.readText()
        assertTrue(html.contains("window.openPdfForFlatten"))
        assertTrue(html.contains("window.renderFlattenPage"))
        assertTrue(html.contains("window.disposeFlattenPrint"))
    }

    @Test
    fun `Package D - double-tap zoom state machines, 40 percent stale-metric guard, and zero lazy anchor checks in Gestures`() {
        // 1. PDF state machine
        val pdfSm = com.example.core.format.PdfDoubleTapStateMachine("doc-a")
        assertFalse(pdfSm.snapshot().initialized)
        pdfSm.onPageFinished(1.0f)
        val uninitPdfPlan = pdfSm.planDoubleTap(1.0f, 3.0f, 3.0f)!!
        assertEquals(com.example.core.format.DoubleTapActionMode.INITIALIZE_THEN_ZOOM, uninitPdfPlan.mode)
        assertEquals("initialize-then-zoom", uninitPdfPlan.action)
        pdfSm.completeDoubleTap(uninitPdfPlan.targetScale)
        assertTrue(pdfSm.snapshot().initialized)

        pdfSm.reset("doc-b")
        assertFalse(pdfSm.snapshot().initialized)
        assertFalse(pdfSm.snapshot().isPageFinished)
        pdfSm.onPageFinished(1.0f)
        pdfSm.onAnchorSpaceInitialized(1.0f)
        assertTrue(pdfSm.snapshot().initialized)
        val focalPdfPlan = pdfSm.planDoubleTap(1.0f, 3.0f, 3.0f)!!
        assertEquals(com.example.core.format.DoubleTapActionMode.FOCAL_ZOOM, focalPdfPlan.mode)
        assertEquals("focal-zoom", focalPdfPlan.action)

        // 2. DOCX state machine
        val docxSm = com.example.core.format.DocxDoubleTapStateMachine("docx-a")
        assertFalse(docxSm.snapshot().initialized)
        docxSm.onPageFinished()
        val uninitDocxPlan = docxSm.planDoubleTap(1.0f)!!
        assertEquals("initialize-then-zoom", uninitDocxPlan.action)
        docxSm.onAnchorSpaceInitialized()
        val focalDocxPlan = docxSm.planDoubleTap(1.0f)!!
        assertEquals("focal-zoom", focalDocxPlan.action)
        docxSm.reset("docx-b")
        assertFalse(docxSm.snapshot().initialized)

        // 3. Text state machine
        val textSm = com.example.core.format.TextDoubleTapStateMachine("text-a")
        assertFalse(textSm.snapshot().initialized)
        textSm.onPageFinished(1.0f)
        val uninitTextPlan = textSm.planDoubleTap(1.0f)!!
        assertEquals("initialize-then-zoom", uninitTextPlan.action)
        textSm.onAnchorSpaceInitialized(1.0f)
        val focalTextPlan = textSm.planDoubleTap(1.0f)!!
        assertEquals("focal-zoom", focalTextPlan.action)
        textSm.reset("text-b")
        assertFalse(textSm.snapshot().initialized)

        // 4. Stale metric delta guard (40% viewport height)
        assertFalse(com.example.core.format.PdfDoubleTapStateMachine.isStaleMetricDelta(400.0, 1000.0))
        assertTrue(com.example.core.format.PdfDoubleTapStateMachine.isStaleMetricDelta(401.0, 1000.0))
        assertTrue(com.example.core.format.PdfDoubleTapStateMachine.isStaleMetricDelta(-450.0, 1000.0))

        // 5. Verify zero lazy classList.contains('zoom-anchor-space') in *Gestures.kt and init hooks present
        fun resolveExisting(vararg candidates: String): java.io.File =
            candidates.map { java.io.File(it) }.first { it.isFile }

        val pdfGestures = resolveExisting(
            "src/main/java/com/example/ui/preview/pdf/PdfWebViewGestures.kt",
            "app/src/main/java/com/example/ui/preview/pdf/PdfWebViewGestures.kt"
        ).readText()
        val docxGestures = resolveExisting(
            "src/main/java/com/example/ui/preview/docx/DocxWebViewGestures.kt",
            "app/src/main/java/com/example/ui/preview/docx/DocxWebViewGestures.kt"
        ).readText()
        val textGestures = resolveExisting(
            "src/main/java/com/example/ui/preview/viewers/TextWebViewGestures.kt",
            "app/src/main/java/com/example/ui/preview/viewers/TextWebViewGestures.kt"
        ).readText()

        assertFalse(pdfGestures.contains("zoom-anchor-space"))
        assertFalse(docxGestures.contains("zoom-anchor-space"))
        assertFalse(textGestures.contains("zoom-anchor-space"))
        assertFalse(pdfGestures.contains("zoomBy("))
        assertFalse(docxGestures.contains("zoomBy("))
        assertFalse(textGestures.contains("zoomBy("))

        val searchHtml = resolveExisting(
            "src/main/assets/pdfjs/search.html",
            "app/src/main/assets/pdfjs/search.html"
        ).readText()
        assertTrue(searchHtml.contains("pdfDoubleTapAt"))
        assertTrue(searchHtml.contains("schedulePdfCrispRerender"))

        val docxViewerJs = resolveExisting(
            "src/main/assets/docx_viewer/viewer.js",
            "app/src/main/assets/docx_viewer/viewer.js"
        ).readText()
        assertTrue(docxViewerJs.contains("doubleTapAt"))
        assertTrue(docxViewerJs.contains("installZoomTouchHandlers"))

        val textSupport = resolveExisting(
            "src/main/java/com/example/ui/screens/DocumentPreviewSupport.kt",
            "app/src/main/java/com/example/ui/screens/DocumentPreviewSupport.kt"
        ).readText()
        assertTrue(textSupport.contains("textDoubleTapAt"))
        assertTrue(textSupport.contains("installTextZoomTouchHandlers"))
    }

    @Test
    fun `Package E - OOXML extractor parses slide size, sldIdLst order, backgrounds, cropped images, grpSp transforms, and text boxes`() {
        val tempRoot = kotlin.io.path.createTempDirectory("pptx_extract_test").toFile()
        try {
            val photoBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 1, 2, 3, 4)
            val bgBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 9, 8, 7)
            val groupPhotoBytes = byteArrayOf(0x47, 0x49, 0x46, 0x38, 0x39, 0x61)

            val presentationXml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <p:presentation xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                                xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                  <p:sldIdLst>
                    <p:sldId id="257" r:id="rIdS2"/>
                    <p:sldId id="256" r:id="rIdS1"/>
                  </p:sldIdLst>
                  <p:sldSz cx="12192000" cy="6858000"/>
                </p:presentation>
            """.trimIndent()

            val presRels = """
                <?xml version="1.0" encoding="UTF-8"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rIdS1" Target="slides/slide1.xml"/>
                  <Relationship Id="rIdS2" Target="slides/slide2.xml"/>
                </Relationships>
            """.trimIndent()

            val slide2Rels = """
                <?xml version="1.0" encoding="UTF-8"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rIdBg" Target="../media/bg.jpg"/>
                  <Relationship Id="rIdPic" Target="../media/photo.png"/>
                  <Relationship Id="rIdGrpPic" Target="../media/group.gif"/>
                  <Relationship Id="rIdExt" Target="https://example.com/leak.png" TargetMode="External"/>
                </Relationships>
            """.trimIndent()

            val slide2Xml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                       xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"
                       xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                  <p:cSld>
                    <p:bg>
                      <p:bgPr>
                        <a:solidFill><a:srgbClr val="1E293B"/></a:solidFill>
                        <a:blipFill><a:blip r:embed="rIdBg"/></a:blipFill>
                      </p:bgPr>
                    </p:bg>
                    <p:spTree>
                      <p:sp>
                        <p:nvSpPr><p:nvPr><p:ph type="ctrTitle"/></p:nvPr></p:nvSpPr>
                        <p:spPr>
                          <a:xfrm><a:off x="609600" y="342900"/><a:ext cx="10972800" cy="1371600"/></a:xfrm>
                          <a:solidFill><a:srgbClr val="0F172A"/></a:solidFill>
                        </p:spPr>
                        <p:txBody>
                          <a:p><a:pPr algn="ctr"/><a:r><a:rPr sz="2800" b="1"><a:solidFill><a:srgbClr val="F8FAFC"/></a:solidFill></a:rPr><a:t>Atelier Stage</a:t></a:r></a:p>
                        </p:txBody>
                      </p:sp>
                      <p:pic>
                        <p:nvPicPr><p:cNvPr id="2" name="Chart" descr="Revenue Chart"/></p:nvPicPr>
                        <p:blipFill>
                          <a:blip r:embed="rIdPic"/>
                          <a:srcRect l="10000" t="20000" r="10000" b="5000"/>
                        </p:blipFill>
                        <p:spPr><a:xfrm><a:off x="1219200" y="685800"/><a:ext cx="6096000" cy="3429000"/></a:xfrm></p:spPr>
                      </p:pic>
                      <p:pic>
                        <p:nvPicPr><p:cNvPr id="3" name="External" descr="Should ignore"/></p:nvPicPr>
                        <p:blipFill><a:blip r:embed="rIdExt"/></p:blipFill>
                        <p:spPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="1000000" cy="1000000"/></a:xfrm></p:spPr>
                      </p:pic>
                      <p:grpSp>
                        <p:grpSpPr>
                          <a:xfrm>
                            <a:off x="6096000" y="3429000"/><a:ext cx="3048000" cy="1714500"/>
                            <a:chOff x="0" y="0"/><a:chExt cx="3048000" cy="1714500"/>
                          </a:xfrm>
                        </p:grpSpPr>
                        <p:pic>
                          <p:nvPicPr><p:cNvPr id="4" name="Grouped" descr="Grouped Asset"/></p:nvPicPr>
                          <p:blipFill><a:blip r:embed="rIdGrpPic"/></p:blipFill>
                          <p:spPr><a:xfrm><a:off x="1524000" y="0"/><a:ext cx="1524000" cy="1714500"/></a:xfrm></p:spPr>
                        </p:pic>
                      </p:grpSp>
                    </p:spTree>
                  </p:cSld>
                </p:sld>
            """.trimIndent()

            val slide1Xml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                       xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
                  <p:cSld><p:spTree><p:sp>
                    <p:nvSpPr><p:nvPr><p:ph type="title"/></p:nvPr></p:nvSpPr>
                    <p:spPr><a:xfrm><a:off x="609600" y="685800"/><a:ext cx="9000000" cy="1000000"/></a:xfrm></p:spPr>
                    <p:txBody><a:p><a:r><a:t>Second Ordered Slide</a:t></a:r></a:p></p:txBody>
                  </p:sp></p:spTree></p:cSld>
                </p:sld>
            """.trimIndent()

            val pptx = java.io.File(tempRoot, "visual.pptx")
            java.util.zip.ZipOutputStream(pptx.outputStream()).use { zos ->
                fun writeEntry(name: String, bytes: ByteArray) {
                    zos.putNextEntry(java.util.zip.ZipEntry(name))
                    zos.write(bytes)
                    zos.closeEntry()
                }
                writeEntry("ppt/presentation.xml", presentationXml.toByteArray())
                writeEntry("ppt/_rels/presentation.xml.rels", presRels.toByteArray())
                writeEntry("ppt/slides/_rels/slide2.xml.rels", slide2Rels.toByteArray())
                writeEntry("ppt/slides/slide1.xml", slide1Xml.toByteArray())
                writeEntry("ppt/slides/slide2.xml", slide2Xml.toByteArray())
                writeEntry("ppt/media/photo.png", photoBytes)
                writeEntry("ppt/media/bg.jpg", bgBytes)
                writeEntry("ppt/media/group.gif", groupPhotoBytes)
            }

            assertEquals(2, com.example.core.format.PresentationSlideExtractor.peekSlideCount(pptx))
            assertTrue(
                photoBytes.contentEquals(
                    com.example.core.format.PresentationSlideExtractor.readBoundedMediaEntry(
                        pptx,
                        "ppt/media/photo.png"
                    )
                )
            )
            assertEquals(
                null,
                com.example.core.format.PresentationSlideExtractor.readBoundedMediaEntry(
                    pptx,
                    "ppt/media/photo.png",
                    maxBytes = 4
                )
            )

            val deck = com.example.core.format.PresentationSlideExtractor.extract(pptx, maxSlides = 50)
            assertEquals(null, deck.note)
            assertFalse(deck.isTextOnlyFormat)
            assertEquals(2, deck.totalSlideCountInArchive)
            assertEquals(12_192_000L, deck.slideWidthEmu)
            assertEquals(6_858_000L, deck.slideHeightEmu)
            assertEquals(2, deck.slides.size)

            // Presentation sldIdLst reversed order: slide2.xml must be slideNumber 1!
            val first = deck.slides[0]
            assertEquals(1, first.slideNumber)
            assertEquals("Atelier Stage", first.title)
            assertEquals("#1E293B", first.backgroundHex)
            assertEquals("ppt/media/bg.jpg", first.backgroundImageEntry)
            assertEquals(2, first.imageElements.size)

            val directImg = first.imageElements[0]
            assertEquals("ppt/media/photo.png", directImg.mediaEntryPath)
            assertEquals("Revenue Chart", directImg.description)
            assertEquals(0.1f, directImg.bounds.left, 0.001f)
            assertEquals(0.1f, directImg.bounds.top, 0.001f)
            assertEquals(0.5f, directImg.bounds.width, 0.001f)
            assertEquals(0.5f, directImg.bounds.height, 0.001f)
            assertEquals(0.1f, directImg.crop.left, 0.001f)
            assertEquals(0.2f, directImg.crop.top, 0.001f)
            assertEquals(0.1f, directImg.crop.right, 0.001f)
            assertEquals(0.05f, directImg.crop.bottom, 0.001f)

            val groupedImg = first.imageElements[1]
            assertEquals("ppt/media/group.gif", groupedImg.mediaEntryPath)
            assertEquals(0.625f, groupedImg.bounds.left, 0.001f)
            assertEquals(0.5f, groupedImg.bounds.top, 0.001f)
            assertEquals(0.125f, groupedImg.bounds.width, 0.001f)
            assertEquals(0.25f, groupedImg.bounds.height, 0.001f)

            assertEquals(1, first.textBoxes.size)
            val titleBox = first.textBoxes[0]
            assertTrue(titleBox.isTitle)
            assertTrue(titleBox.isBoldHint)
            assertTrue(titleBox.alignCenter)
            assertEquals(28f, titleBox.fontSizeSpHint!!, 0.01f)
            assertEquals("#0F172A", titleBox.fillHex)
            assertEquals("#F8FAFC", titleBox.textColorHex)

            assertEquals("Second Ordered Slide", deck.slides[1].title)

            // Verify .odp flags isTextOnlyFormat = true
            val odp = java.io.File(tempRoot, "textonly.odp")
            java.util.zip.ZipOutputStream(odp.outputStream()).use { zos ->
                zos.putNextEntry(java.util.zip.ZipEntry("content.xml"))
                zos.write(
                    """
                        <office:document-content xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0"
                          xmlns:draw="urn:oasis:names:tc:opendocument:xmlns:drawing:1.0"
                          xmlns:text="urn:oasis:names:tc:opendocument:xmlns:text:1.0">
                          <office:body><office:presentation>
                            <draw:page draw:name="Intro"><draw:frame><draw:text-box><text:p>ODP Heading</text:p></draw:text-box></draw:frame></draw:page>
                          </office:presentation></office:body>
                        </office:document-content>
                    """.trimIndent().toByteArray()
                )
                zos.closeEntry()
            }
            val odpDeck = com.example.core.format.PresentationSlideExtractor.extract(odp)
            assertTrue(odpDeck.isTextOnlyFormat)
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun `Package E - SlideBitmapLruCache distance-aware eviction, inSampleSize bounds, and zero optimizationReason in UI`() {
        assertEquals(24L * 1024L * 1024L, com.example.core.format.PptxPreviewPolicy.SLIDE_BITMAP_LRU_BUDGET_BYTES)
        assertEquals(12L * 1024L * 1024L, com.example.core.format.PptxPreviewPolicy.LOW_RAM_SLIDE_BITMAP_LRU_BUDGET_BYTES)

        assertEquals(
            2,
            com.example.core.format.PptxPreviewPolicy.computeBitmapInSampleSize(
                rawWidthPx = 3000,
                rawHeightPx = 2000,
                targetWidthPx = 1000,
                targetHeightPx = 1000
            )
        )
        assertEquals(
            4,
            com.example.core.format.PptxPreviewPolicy.computeBitmapInSampleSize(
                rawWidthPx = 3200,
                rawHeightPx = 2000,
                targetWidthPx = 1000,
                targetHeightPx = 1000
            )
        )

        val cache = com.example.core.format.SlideBitmapLruCache<String>(maxBudgetBytes = 100L)
        fun key(slide: Int) = com.example.core.format.SlideBitmapCacheKey("/deck.pptx", slide, "ppt/media/img$slide.png", 512)

        cache.updateCurrentSlide(5)
        cache.put(key(4), "s4", 25L)   // dist 1
        cache.put(key(6), "s6", 25L)   // dist 1
        cache.put(key(1), "s1", 25L)   // dist 4
        cache.put(key(15), "s15", 25L) // dist 10 (total 100 <= 100)
        assertEquals(100L, cache.totalBytes)

        // Adding slide 5 (total 125 > 100) must evict slide 15 (furthest, dist 10) first!
        cache.put(key(5), "s5", 25L)
        val keysAfterFirst = cache.keysSnapshot().map { it.slideNumber }.toSet()
        assertTrue(cache.totalBytes <= 100L)
        assertFalse(keysAfterFirst.contains(15))
        assertTrue(keysAfterFirst.containsAll(listOf(1, 4, 5, 6)))

        // Next, adding slide 5B evicts slide 1 (dist 4) before dist-1 slides 4 and 6
        fun keyAlt(slide: Int) = com.example.core.format.SlideBitmapCacheKey("/deck.pptx", slide, "ppt/media/alt$slide.png", 512)
        cache.put(keyAlt(5), "s5_alt", 25L)
        val keysAfterSecond = cache.keysSnapshot().map { it.slideNumber }.toSet()
        assertTrue(cache.totalBytes <= 100L)
        assertFalse(keysAfterSecond.contains(1))
        assertTrue(keysAfterSecond.containsAll(listOf(4, 5, 6)))

        // Equal-distance LRU tie-breaker: slide 3 and slide 7 are both dist 2 from slide 5
        val tieCache = com.example.core.format.SlideBitmapLruCache<String>(maxBudgetBytes = 100L)
        tieCache.updateCurrentSlide(5)
        tieCache.put(key(3), "s3", 25L) // dist 2, inserted first
        tieCache.put(key(7), "s7", 25L) // dist 2, inserted second
        tieCache.put(key(4), "s4", 25L) // dist 1
        tieCache.put(key(6), "s6", 25L) // dist 1
        tieCache.get(key(3))            // touch slide 3 so slide 7 is now older at dist 2
        tieCache.put(key(5), "s5", 25L) // evicts oldest at max dist -> slide 7
        val tieKeys = tieCache.keysSnapshot().map { it.slideNumber }.toSet()
        assertFalse(tieKeys.contains(7))
        assertTrue(tieKeys.containsAll(listOf(3, 4, 5, 6)))

        // Static guard: zero optimizationReason references under ui/
        val uiRoot = listOf(
            java.io.File("src/main/java/com/example/ui"),
            java.io.File("app/src/main/java/com/example/ui")
        ).first { it.isDirectory }
        val uiHits = uiRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter { it.readText().contains("optimizationReason") }
            .map { it.name }
            .toList()
        assertTrue("Expected zero optimizationReason in UI files, found: $uiHits", uiHits.isEmpty())
    }
}

