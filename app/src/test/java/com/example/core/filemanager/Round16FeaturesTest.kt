package com.example.core.filemanager

import com.example.core.format.DeckZoomPolicy
import com.example.core.format.PdfPagePixelSize
import com.example.core.format.PdfRenderRoute
import com.example.core.format.PdfRenderRoutePolicy
import com.example.core.format.PptxPreviewPolicy
import com.example.core.format.PptxPrintPolicy
import com.example.core.format.PresentationSlideExtractor
import com.example.core.format.SlidePaintModel
import com.example.ui.preview.pptx.PptxViewerState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class Round16FeaturesTest {

    private fun resolveExisting(vararg candidates: String): File =
        candidates.map(::File).first { it.isFile }

    private fun resolveDir(vararg candidates: String): File =
        candidates.map(::File).first { it.isDirectory }

    @Test
    fun `Package A - unified #zoom-layer transform zoom removes zoomBy, PixelCopy, and zoom-anchor-space across DOCX, Text, and PDF`() {
        val docxIndex = resolveExisting("src/main/assets/docx_viewer/index.html", "app/src/main/assets/docx_viewer/index.html").readText()
        val docxJs = resolveExisting("src/main/assets/docx_viewer/viewer.js", "app/src/main/assets/docx_viewer/viewer.js").readText()
        val docxHost = resolveExisting("src/main/java/com/example/ui/preview/docx/DocxWebViewHost.kt", "app/src/main/java/com/example/ui/preview/docx/DocxWebViewHost.kt").readText()
        val docxGestures = resolveExisting("src/main/java/com/example/ui/preview/docx/DocxWebViewGestures.kt", "app/src/main/java/com/example/ui/preview/docx/DocxWebViewGestures.kt").readText()

        val textSupport = resolveExisting("src/main/java/com/example/ui/screens/DocumentPreviewSupport.kt", "app/src/main/java/com/example/ui/screens/DocumentPreviewSupport.kt").readText()
        val textGestures = resolveExisting("src/main/java/com/example/ui/preview/viewers/TextWebViewGestures.kt", "app/src/main/java/com/example/ui/preview/viewers/TextWebViewGestures.kt").readText()
        val textPreviews = resolveExisting("src/main/java/com/example/ui/preview/viewers/TextDocumentPreviews.kt", "app/src/main/java/com/example/ui/preview/viewers/TextDocumentPreviews.kt").readText()

        val pdfHtml = resolveExisting("src/main/assets/pdfjs/search.html", "app/src/main/assets/pdfjs/search.html").readText()
        val pdfHost = resolveExisting("src/main/java/com/example/ui/preview/pdf/PdfWebViewHost.kt", "app/src/main/java/com/example/ui/preview/pdf/PdfWebViewHost.kt").readText()
        val pdfGestures = resolveExisting("src/main/java/com/example/ui/preview/pdf/PdfWebViewGestures.kt", "app/src/main/java/com/example/ui/preview/pdf/PdfWebViewGestures.kt").readText()

        listOf(docxHost, textPreviews, pdfHost).forEach { hostCode ->
            assertTrue(hostCode.contains("setSupportZoom(false)"))
            assertTrue(hostCode.contains("builtInZoomControls = false"))
        }

        listOf(docxGestures, textGestures, pdfGestures).forEach { gestureCode ->
            assertFalse(gestureCode.contains("zoomBy("))
            assertFalse(gestureCode.contains("PixelCopy.request"))
            assertFalse(gestureCode.contains("ValueAnimator.ofFloat"))
            assertFalse(gestureCode.contains("zoom-anchor-space"))
        }

        listOf(docxIndex, textSupport, pdfHtml).forEach { htmlCode ->
            assertTrue(htmlCode.contains("user-scalable=no"))
            assertTrue(htmlCode.contains("zoom-layer"))
            assertTrue(htmlCode.contains("@media print"))
            assertFalse(htmlCode.contains("zoom-anchor-space"))
        }

        assertTrue(docxJs.contains("200ms cubic-bezier(0.25, 0.1, 0.25, 1)"))
        assertTrue(textSupport.contains("200ms cubic-bezier(0.25, 0.1, 0.25, 1)"))
        assertTrue(pdfHtml.contains("200ms cubic-bezier(0.25, 0.1, 0.25, 1)"))
        assertTrue(pdfHtml.contains("setPdfRenderScale"))
    }

    @Test
    fun `Package B - PDF pre-boot PdfRenderer probe gates WebView init and search html runs single-pass`() {
        val pdfScreen = resolveExisting("src/main/java/com/example/ui/preview/pdf/PdfPreviewScreen.kt", "app/src/main/java/com/example/ui/preview/pdf/PdfPreviewScreen.kt").readText()
        val pdfJsBridge = resolveExisting("src/main/java/com/example/ui/preview/pdf/PdfJsBridge.kt", "app/src/main/java/com/example/ui/preview/pdf/PdfJsBridge.kt").readText()
        val pdfHtml = resolveExisting("src/main/assets/pdfjs/search.html", "app/src/main/assets/pdfjs/search.html").readText()

        assertTrue(pdfScreen.contains("var routeResolved by"))
        assertTrue(pdfScreen.contains("probePdfRenderRoute("))
        assertTrue(pdfScreen.contains("if (preflightPassed && routeResolved && pdfErrorMessage == null)"))
        assertFalse(pdfScreen.contains("onRouteSample"))
        assertFalse(pdfJsBridge.contains("onRouteSample"))
        assertFalse(pdfHtml.contains("onRouteSample"))
        assertFalse(pdfHtml.contains("fastPassPixelBudget"))
        assertFalse(pdfHtml.contains("needsUpgradePass"))
        assertFalse(pdfHtml.contains("followupDone"))
        assertFalse(pdfHtml.contains("classifyImageHeavyPage"))

        assertEquals(
            PdfRenderRoute.NATIVE_FALLBACK,
            PdfRenderRoutePolicy.decideRoute(listOf(PdfPagePixelSize(4000, 4000)), isEncrypted = false)
        )
        assertEquals(
            PdfRenderRoute.PDF_JS,
            PdfRenderRoutePolicy.decideRoute(listOf(PdfPagePixelSize(1200, 1600)), isEncrypted = false)
        )
    }

    @Test
    fun `Package C - PresentationSlideExtractor parses AlternateContent Choice, shape blipFill, nested groups, tables, charts, italic, and align`() {
        val tempRoot = kotlin.io.path.createTempDirectory("r16_pptx_extract").toFile()
        try {
            val presentationXml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <p:presentation xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                                xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                  <p:sldIdLst><p:sldId id="256" r:id="rId1"/></p:sldIdLst>
                  <p:sldSz cx="12192000" cy="6858000"/>
                </p:presentation>
            """.trimIndent()
            val presRels = """
                <?xml version="1.0" encoding="UTF-8"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rId1" Target="slides/slide1.xml"/>
                </Relationships>
            """.trimIndent()
            val slide1Rels = """
                <?xml version="1.0" encoding="UTF-8"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rIdShapeImg" Target="../media/shape_bg.png"/>
                  <Relationship Id="rIdNestedImg" Target="../media/nested.png"/>
                  <Relationship Id="rIdFallbackImg" Target="../media/fallback_should_ignore.png"/>
                  <Relationship Id="rIdChart" Target="../charts/chart1.xml"/>
                </Relationships>
            """.trimIndent()
            val chart1Xml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <c:chartSpace xmlns:c="http://schemas.openxmlformats.org/drawingml/2006/chart"
                              xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
                  <c:chart>
                    <c:title><c:tx><c:rich><a:p><a:r><a:t>Q4 Growth</a:t></a:r></a:p></c:rich></c:tx></c:title>
                    <c:plotArea><c:barChart/></c:plotArea>
                  </c:chart>
                </c:chartSpace>
            """.trimIndent()
            val slide1Xml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                       xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"
                       xmlns:mc="http://schemas.openxmlformats.org/markup-compatibility/2006"
                       xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                  <p:cSld><p:spTree>
                    <p:sp>
                      <p:spPr>
                        <a:xfrm><a:off x="0" y="0"/><a:ext cx="3048000" cy="1714500"/></a:xfrm>
                        <a:blipFill><a:blip r:embed="rIdShapeImg"/></a:blipFill>
                      </p:spPr>
                      <p:txBody>
                        <a:p><a:pPr algn="r"/><a:r><a:rPr i="1" b="1"/><a:t>Right Italic Heading</a:t></a:r></a:p>
                      </p:txBody>
                    </p:sp>
                    <p:grpSp>
                      <p:grpSpPr>
                        <a:xfrm>
                          <a:off x="0" y="0"/><a:ext cx="12192000" cy="6858000"/>
                          <a:chOff x="0" y="0"/><a:chExt cx="12192000" cy="6858000"/>
                        </a:xfrm>
                      </p:grpSpPr>
                      <p:grpSp>
                        <p:grpSpPr>
                          <a:xfrm>
                            <a:off x="6096000" y="0"/><a:ext cx="6096000" cy="3429000"/>
                            <a:chOff x="0" y="0"/><a:chExt cx="6096000" cy="3429000"/>
                          </a:xfrm>
                        </p:grpSpPr>
                        <p:pic>
                          <p:nvPicPr><p:cNvPr id="7" name="Deep" descr="Nested Photo"/></p:nvPicPr>
                          <p:blipFill><a:blip r:embed="rIdNestedImg"/></p:blipFill>
                          <p:spPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="3048000" cy="1714500"/></a:xfrm></p:spPr>
                        </p:pic>
                      </p:grpSp>
                    </p:grpSp>
                    <p:graphicFrame>
                      <p:xfrm><a:off x="1219200" y="3429000"/><a:ext cx="4876800" cy="2057400"/></p:xfrm>
                      <a:graphic><a:graphicData>
                        <a:tbl>
                          <a:tr><a:tc><a:txBody><a:p><a:r><a:t>Metric</a:t></a:r></a:p></a:txBody></a:tc><a:tc><a:txBody><a:p><a:r><a:t>Value</a:t></a:r></a:p></a:txBody></a:tc></a:tr>
                          <a:tr><a:tc><a:txBody><a:p><a:r><a:t>ARR</a:t></a:r></a:p></a:txBody></a:tc><a:tc><a:txBody><a:p><a:r><a:t>12M</a:t></a:r></a:p></a:txBody></a:tc></a:tr>
                        </a:tbl>
                      </a:graphicData></a:graphic>
                    </p:graphicFrame>
                    <p:graphicFrame>
                      <p:xfrm><a:off x="6096000" y="3429000"/><a:ext cx="4876800" cy="2057400"/></p:xfrm>
                      <a:graphic><a:graphicData>
                        <c:chart xmlns:c="http://schemas.openxmlformats.org/drawingml/2006/chart" r:id="rIdChart"/>
                      </a:graphicData></a:graphic>
                    </p:graphicFrame>
                    <mc:AlternateContent>
                      <mc:Choice Requires="a14">
                        <p:sp>
                          <p:spPr><a:xfrm><a:off x="0" y="1800000"/><a:ext cx="3048000" cy="900000"/></a:xfrm></p:spPr>
                          <p:txBody><a:p><a:pPr algn="just"/><a:r><a:t>Choice Branch Text</a:t></a:r></a:p></p:txBody>
                        </p:sp>
                      </mc:Choice>
                      <mc:Fallback>
                        <p:pic>
                          <p:nvPicPr><p:cNvPr id="99" name="Fallback" descr="Should skip"/></p:nvPicPr>
                          <p:blipFill><a:blip r:embed="rIdFallbackImg"/></p:blipFill>
                          <p:spPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="1000000" cy="1000000"/></a:xfrm></p:spPr>
                        </p:pic>
                      </mc:Fallback>
                    </mc:AlternateContent>
                  </p:spTree></p:cSld>
                </p:sld>
            """.trimIndent()

            val pptx = File(tempRoot, "rich.pptx")
            ZipOutputStream(pptx.outputStream()).use { zos ->
                fun put(name: String, data: ByteArray) {
                    zos.putNextEntry(ZipEntry(name))
                    zos.write(data)
                    zos.closeEntry()
                }
                put("ppt/presentation.xml", presentationXml.toByteArray())
                put("ppt/_rels/presentation.xml.rels", presRels.toByteArray())
                put("ppt/slides/_rels/slide1.xml.rels", slide1Rels.toByteArray())
                put("ppt/slides/slide1.xml", slide1Xml.toByteArray())
                put("ppt/charts/chart1.xml", chart1Xml.toByteArray())
                put("ppt/media/shape_bg.png", byteArrayOf(1, 2, 3))
                put("ppt/media/nested.png", byteArrayOf(4, 5, 6))
                put("ppt/media/fallback_should_ignore.png", byteArrayOf(7, 8, 9))
            }

            val deck = PresentationSlideExtractor.extract(pptx, maxSlides = 20)
            assertEquals(1, deck.slides.size)
            val s1 = deck.slides[0]

            // Shape blipFill + 2-level nested group photo extracted; mc:Fallback skipped!
            val imageEntries = s1.imageElements.map { it.mediaEntryPath }.toSet()
            assertTrue(imageEntries.contains("ppt/media/shape_bg.png"))
            assertTrue(imageEntries.contains("ppt/media/nested.png"))
            assertFalse(imageEntries.contains("ppt/media/fallback_should_ignore.png"))

            // Text alignment, italic, and Choice branch
            assertEquals(2, s1.textBoxes.size)
            val headingBox = s1.textBoxes[0]
            assertTrue(headingBox.isItalicHint)
            assertTrue(headingBox.isBoldHint)
            assertEquals(PresentationSlideExtractor.SlideTextAlign.END, headingBox.textAlign)
            val choiceBox = s1.textBoxes[1]
            assertEquals(listOf("Choice Branch Text"), choiceBox.paragraphs)
            assertEquals(PresentationSlideExtractor.SlideTextAlign.JUSTIFY, choiceBox.textAlign)

            // Table & Chart extraction
            assertEquals(1, s1.tables.size)
            assertEquals(listOf(listOf("Metric", "Value"), listOf("ARR", "12M")), s1.tables[0].rows)
            assertEquals(1, s1.charts.size)
            assertEquals("Q4 Growth", s1.charts[0].title)
            assertEquals("Bar Chart", s1.charts[0].chartTypeHint)
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun `Package C4 - DeckZoomPolicy enforces 1x-4x range, double-tap toggle, focal pinch, and edge clamping`() {
        assertEquals(1.0f, DeckZoomPolicy.clampScale(0.2f), 0.001f)
        assertEquals(4.0f, DeckZoomPolicy.clampScale(9.5f), 0.001f)
        assertEquals(1.0f, DeckZoomPolicy.clampScale(Float.NaN), 0.001f)

        assertEquals(4.0f, DeckZoomPolicy.doubleTapTargetScale(1.0f), 0.001f)
        assertEquals(1.0f, DeckZoomPolicy.doubleTapTargetScale(2.5f), 0.001f)

        val tappedIn = DeckZoomPolicy.computeDoubleTapState(
            current = DeckZoomPolicy.DeckTransformState(),
            tapX = 200f,
            tapY = 400f,
            viewportWidthPx = 1000f,
            viewportHeightPx = 2000f
        )
        assertEquals(4.0f, tappedIn.scale, 0.001f)
        assertTrue(tappedIn.isZoomed)
        val maxX = DeckZoomPolicy.maxPanForDimension(1000f, 4.0f)
        val maxY = DeckZoomPolicy.maxPanForDimension(2000f, 4.0f)
        assertTrue(tappedIn.panX in -maxX..maxX)
        assertTrue(tappedIn.panY in -maxY..maxY)

        val tappedOut = DeckZoomPolicy.computeDoubleTapState(
            current = tappedIn,
            tapX = 200f,
            tapY = 400f,
            viewportWidthPx = 1000f,
            viewportHeightPx = 2000f
        )
        assertEquals(1.0f, tappedOut.scale, 0.001f)
        assertEquals(0f, tappedOut.panX, 0.001f)
        assertEquals(0f, tappedOut.panY, 0.001f)
    }

    @Test
    fun `Package E - PptxViewerState autoplay cadence, timer reset, landscape toggle, and Saver round-trip`() {
        val state = PptxViewerState(initialTotalSlides = 8)
        assertFalse(state.isAutoAdvanceEnabled)
        assertEquals(5, state.autoAdvanceSeconds)
        assertFalse(state.isLandscapeFullscreen)

        state.toggleAutoAdvance()
        assertTrue(state.isAutoAdvanceEnabled)
        val tokenAfterToggle = state.autoAdvanceResetToken
        assertTrue(tokenAfterToggle > 0)

        state.cycleAutoAdvanceInterval()
        assertEquals(10, state.autoAdvanceSeconds)
        state.cycleAutoAdvanceInterval()
        assertEquals(3, state.autoAdvanceSeconds)
        state.cycleAutoAdvanceInterval()
        assertEquals(5, state.autoAdvanceSeconds)
        assertTrue(state.autoAdvanceResetToken > tokenAfterToggle)

        val beforeReset = state.autoAdvanceResetToken
        state.resetAutoAdvanceTimer()
        assertEquals(beforeReset + 1, state.autoAdvanceResetToken)

        state.setAutoAdvanceInterval(99)
        assertEquals(PptxViewerState.DEFAULT_AUTO_ADVANCE_SECONDS, state.autoAdvanceSeconds)

        state.toggleLandscapeFullscreen()
        assertTrue(state.isLandscapeFullscreen)
        state.enterSlideshow(startSlide = 4)
        assertEquals(4, state.currentSlide)
        assertTrue(state.isSlideshowActive)

        state.exitSlideshow()
        assertFalse(state.isSlideshowActive)
        assertFalse(state.isAutoAdvanceEnabled)
        assertFalse(state.isLandscapeFullscreen)
    }

    @Test
    fun `Package F - PptxPrintPolicy caps pixels and SlidePaintModel builds valid visual spec and folio`() {
        val (wPt, hPt) = PptxPrintPolicy.computeSlidePdfPageSizePt(12_192_000L, 6_858_000L)
        assertEquals(720, wPt)
        assertEquals(405, hPt)
        val pxSize = PptxPrintPolicy.computeSlideBitmapSizePx(wPt, hPt)
        assertTrue(pxSize.areaPx <= PptxPrintPolicy.MAX_SLIDE_PIXELS)
        assertTrue(pxSize.widthPx <= PptxPrintPolicy.MAX_SLIDE_DIM_PX)
        assertTrue(pxSize.heightPx <= PptxPrintPolicy.MAX_SLIDE_DIM_PX)

        assertEquals("Preparing print — slide 3 of 12", PptxPrintPolicy.formatProgressText(3, 12))
        assertEquals("Preparing print\u2026", PptxPrintPolicy.formatProgressText(0, 0))

        val tempRoot = kotlin.io.path.createTempDirectory("r16_print_test").toFile()
        try {
            val out = PptxPrintPolicy.buildTempPrintFile(tempRoot, "Board Deck 2026.pptx")
            assertEquals("print", out.parentFile?.name)
            assertTrue(out.name.endsWith("-print.pdf"))
            out.parentFile?.mkdirs()
            out.writeText("%PDF-1.4")
            assertTrue(PptxPrintPolicy.cleanupTempPrintFile(out))
            assertFalse(out.exists())
        } finally {
            tempRoot.deleteRecursively()
        }

        val textOnlySlide = PresentationSlideExtractor.ExtractedSlide(
            slideNumber = 2,
            title = "Legacy Agenda",
            bodyParagraphs = listOf("Point A", "Point B")
        )
        val folioSpec = SlidePaintModel.build(textOnlySlide, isDarkSurfaceFallback = false)
        assertFalse(folioSpec.hasVisualLayout)
        assertNotNull(folioSpec.folio)
        assertEquals("Legacy Agenda", folioSpec.folio?.title)

        val visualSlide = PresentationSlideExtractor.ExtractedSlide(
            slideNumber = 1,
            title = "Visual",
            bodyParagraphs = emptyList(),
            textBoxes = listOf(
                PresentationSlideExtractor.SlideTextBox(
                    bounds = PresentationSlideExtractor.NormalizedRect(0.1f, 0.1f, 0.8f, 0.2f),
                    paragraphs = listOf("Hello"),
                    fillHex = "111827",
                    textColorHex = "1E293B" // deliberately low contrast against dark fill -> auto-corrected!
                )
            )
        )
        val visualSpec = SlidePaintModel.build(visualSlide, isDarkSurfaceFallback = false)
        assertTrue(visualSpec.hasVisualLayout)
        assertNull(visualSpec.folio)
        assertEquals(0xFFF8FAFCL, visualSpec.textBoxes.first().inkArgb)
    }

    @Test
    fun `Global hygiene - zero coral hexes in Round 16 files and no temporary artifacts at root`() {
        val forbidden = Regex("""#(cc785c|e08567|a9583e)""", RegexOption.IGNORE_CASE)
        val printHelper = resolveExisting("src/main/java/com/example/utils/FilePrintHelper.kt", "app/src/main/java/com/example/utils/FilePrintHelper.kt").readText()
        val slidePainter = resolveExisting("src/main/java/com/example/ui/preview/pptx/SlideGraphicsPainter.kt", "app/src/main/java/com/example/ui/preview/pptx/SlideGraphicsPainter.kt").readText()
        val pptxViewer = resolveExisting("src/main/java/com/example/ui/preview/pptx/PptxNativeDeckViewer.kt", "app/src/main/java/com/example/ui/preview/pptx/PptxNativeDeckViewer.kt").readText()
        val pptxOverlay = resolveExisting("src/main/java/com/example/ui/preview/pptx/PptxSlideshowOverlay.kt", "app/src/main/java/com/example/ui/preview/pptx/PptxSlideshowOverlay.kt").readText()

        listOf(printHelper, slidePainter, pptxViewer, pptxOverlay).forEach { code ->
            assertFalse("Forbidden coral/orange hex found!", forbidden.containsMatchIn(code))
        }

        val srcRoot = resolveDir("src/main/java", "app/src/main/java")
        val leftovers = srcRoot.walkTopDown()
            .filter { it.isFile && (it.name == "PptxWebViewHost.kt" || it.readText().contains("RenderEngine.WEB_STREAM")) }
            .map { it.name }
            .toList()
        assertTrue("Expected zero PptxWebViewHost or WEB_STREAM references, found $leftovers", leftovers.isEmpty())
    }
}
