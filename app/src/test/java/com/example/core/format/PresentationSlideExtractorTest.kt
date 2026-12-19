package com.example.core.format

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class PresentationSlideExtractorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `extracts slides and speaker notes from synthetic pptx zip in slide order`() {
        val file = createZipFile(
            name = "sample.pptx",
            entries = listOf(
                "ppt/slides/slide2.xml" to slideXml("Second Slide Title", listOf("Metric A: 42%", "Metric B: 99%")),
                "ppt/slides/slide1.xml" to slideXml("Quarterly Review", listOf("Summary bullet one")),
                "ppt/notesSlides/notesSlide1.xml" to notesXml("1", "Remember to introduce the Q4 roadmap.")
            )
        )

        val deck = PresentationSlideExtractor.extract(file, maxSlides = 50)
        assertEquals("PPTX", deck.formatLabel)
        assertFalse(deck.truncated)
        assertEquals(2, deck.slides.size)

        assertEquals(1, deck.slides[0].slideNumber)
        assertEquals("Quarterly Review", deck.slides[0].title)
        assertEquals(listOf("Summary bullet one"), deck.slides[0].bodyParagraphs)
        assertEquals("Remember to introduce the Q4 roadmap.", deck.slides[0].speakerNotes)

        assertEquals(2, deck.slides[1].slideNumber)
        assertEquals("Second Slide Title", deck.slides[1].title)
        assertEquals(listOf("Metric A: 42%", "Metric B: 99%"), deck.slides[1].bodyParagraphs)
    }

    @Test
    fun `enforces maxSlides ceiling on large ooxml decks`() {
        val file = createZipFile(
            name = "large.pptx",
            entries = (1..5).map { n ->
                "ppt/slides/slide$n.xml" to slideXml("Slide Header $n", listOf("Point $n"))
            }
        )

        val deck = PresentationSlideExtractor.extract(file, maxSlides = 3)
        assertTrue(deck.truncated)
        assertEquals(3, deck.slides.size)
    }

    @Test
    fun `extracts pages and presenter notes from synthetic odp archive`() {
        val contentXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <office:document-content xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0"
                                     xmlns:draw="urn:oasis:names:tc:opendocument:xmlns:drawing:1.0"
                                     xmlns:text="urn:oasis:names:tc:opendocument:xmlns:text:1.0"
                                     xmlns:presentation="urn:oasis:names:tc:opendocument:xmlns:presentation:1.0">
              <office:body>
                <office:presentation>
                  <draw:page draw:name="Intro">
                    <draw:frame><draw:text-box>
                      <text:p>OpenDocument Roadmap</text:p>
                      <text:p>Offline presentation rendering</text:p>
                    </draw:text-box></draw:frame>
                    <presentation:notes>
                      <draw:frame><draw:text-box><text:p>Speak slowly on intro.</text:p></draw:text-box></draw:frame>
                    </presentation:notes>
                  </draw:page>
                </office:presentation>
              </office:body>
            </office:document-content>
        """.trimIndent()

        val file = createZipFile("deck.odp", listOf("content.xml" to contentXml))
        val deck = PresentationSlideExtractor.extract(file, maxSlides = 20)

        assertEquals("ODP", deck.formatLabel)
        assertEquals(1, deck.slides.size)
        assertEquals("OpenDocument Roadmap", deck.slides[0].title)
        assertEquals(listOf("Offline presentation rendering"), deck.slides[0].bodyParagraphs)
        assertEquals("Speak slowly on intro.", deck.slides[0].speakerNotes)
    }

    @Test
    fun `parses synthetic legacy ppt binary stream and skips main master text`() {
        val masterBytes = buildRecord(
            recVer = 0xF,
            recType = 1016, // RT_MAIN_MASTER
            payload = buildRecord(recVer = 0, recType = 4008, payload = "Click to edit Master title".toByteArray(Charset.forName("windows-1252")))
        )
        val slide1Bytes = buildRecord(
            recVer = 0xF,
            recType = 1006, // RT_SLIDE
            payload = concat(
                buildTextCharsAtom("Legacy Finance Deck"),
                buildTextBytesAtom("Revenue increased 18% YoY")
            )
        )
        val slide2Bytes = buildRecord(
            recVer = 0xF,
            recType = 1006, // RT_SLIDE
            payload = buildTextCharsAtom("Closing Summary\rNext steps agreed")
        )

        val stream = concat(masterBytes, slide1Bytes, slide2Bytes)
        val deck = PresentationSlideExtractor.parsePowerPointDocumentStream(stream, maxSlides = 20)

        assertEquals("PPT", deck.formatLabel)
        assertEquals(2, deck.slides.size)
        assertEquals("Legacy Finance Deck", deck.slides[0].title)
        assertEquals(listOf("Revenue increased 18% YoY"), deck.slides[0].bodyParagraphs)
        assertEquals("Closing Summary", deck.slides[1].title)
        assertEquals(listOf("Next steps agreed"), deck.slides[1].bodyParagraphs)
    }

    @Test
    fun `resolves missing placeholder xfrm from slideLayout and slideMaster plus theme colors and bgRef`() {
        val themeXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <a:theme xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
              <a:themeElements>
                <a:clrScheme name="CobaltTheme">
                  <a:dk1><a:srgbClr val="0F172A"/></a:dk1>
                  <a:lt1><a:srgbClr val="F8FAFC"/></a:lt1>
                  <a:accent1><a:srgbClr val="2563EB"/></a:accent1>
                </a:clrScheme>
              </a:themeElements>
            </a:theme>
        """.trimIndent()
        val masterXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <p:sldMaster xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                         xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
              <p:cSld>
                <p:bg><p:bgRef idx="1001"><a:schemeClr val="accent1"/></p:bgRef></p:bg>
                <p:spTree>
                  <p:sp>
                    <p:nvSpPr><p:cNvPr id="2" name="MasterTitle"/><p:cNvSpPr/><p:nvPr><p:ph type="title"/></p:nvPr></p:nvSpPr>
                    <p:spPr><a:xfrm><a:off x="609600" y="342900"/><a:ext cx="10972800" cy="1028700"/></a:xfrm></p:spPr>
                  </p:sp>
                </p:spTree>
              </p:cSld>
            </p:sldMaster>
        """.trimIndent()
        val layoutXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <p:sldLayout xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                         xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
              <p:cSld>
                <p:spTree>
                  <p:sp>
                    <p:nvSpPr><p:cNvPr id="3" name="LayoutBody"/><p:cNvSpPr/><p:nvPr><p:ph type="body" idx="1"/></p:nvPr></p:nvSpPr>
                    <p:spPr><a:xfrm><a:off x="1219200" y="1714500"/><a:ext cx="9753600" cy="3429000"/></a:xfrm></p:spPr>
                  </p:sp>
                </p:spTree>
              </p:cSld>
            </p:sldLayout>
        """.trimIndent()
        val slideXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                   xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
              <p:cSld><p:spTree>
                <p:sp>
                  <p:nvSpPr><p:cNvPr id="2" name="SlideTitle"/><p:cNvSpPr/><p:nvPr><p:ph type="title"/></p:nvPr></p:nvSpPr>
                  <p:txBody><a:p><a:r><a:rPr><a:solidFill><a:schemeClr val="lt1"/></a:solidFill></a:rPr><a:t>Inherited Layout Title</a:t></a:r></a:p></p:txBody>
                </p:sp>
                <p:sp>
                  <p:nvSpPr><p:cNvPr id="3" name="SlideBody"/><p:cNvSpPr/><p:nvPr><p:ph idx="1"/></p:nvPr></p:nvSpPr>
                  <p:txBody><a:p><a:r><a:t>Inherited body bounds</a:t></a:r></a:p></p:txBody>
                </p:sp>
              </p:spTree></p:cSld>
            </p:sld>
        """.trimIndent()
        val slideRels = """
            <?xml version="1.0" encoding="UTF-8"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideLayout" Target="../slideLayouts/slideLayout1.xml"/>
            </Relationships>
        """.trimIndent()
        val layoutRels = """
            <?xml version="1.0" encoding="UTF-8"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideMaster" Target="../slideMasters/slideMaster1.xml"/>
            </Relationships>
        """.trimIndent()
        val masterRels = """
            <?xml version="1.0" encoding="UTF-8"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/theme" Target="../theme/theme1.xml"/>
            </Relationships>
        """.trimIndent()

        val file = createZipFile(
            "layout_inherit.pptx",
            listOf(
                "ppt/theme/theme1.xml" to themeXml,
                "ppt/slideMasters/slideMaster1.xml" to masterXml,
                "ppt/slideMasters/_rels/slideMaster1.xml.rels" to masterRels,
                "ppt/slideLayouts/slideLayout1.xml" to layoutXml,
                "ppt/slideLayouts/_rels/slideLayout1.xml.rels" to layoutRels,
                "ppt/slides/slide1.xml" to slideXml,
                "ppt/slides/_rels/slide1.xml.rels" to slideRels
            )
        )

        val deck = PresentationSlideExtractor.extract(file, maxSlides = 20)
        assertEquals(1, deck.slides.size)
        val slide = deck.slides[0]
        assertEquals("#2563EB", slide.backgroundHex)
        assertEquals(2, slide.textBoxes.size)
        assertEquals(0.05f, slide.textBoxes[0].bounds.left, 0.01f)
        assertEquals("#F8FAFC", slide.textBoxes[0].textColorHex)
        assertEquals(0.10f, slide.textBoxes[1].bounds.left, 0.01f)
        assertEquals(0.25f, slide.textBoxes[1].bounds.top, 0.01f)
    }

    @Test
    fun `extracts AlternateContent, nested grpSp transform, tblGrid spans, chart title fallback, and safe image crops`() {
        val presentationXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <p:presentation xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">
              <p:sldSz cx="0" cy="0"/>
            </p:presentation>
        """.trimIndent()
        val slideXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                   xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"
                   xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"
                   xmlns:mc="http://schemas.openxmlformats.org/markup-compatibility/2006"
                   xmlns:c="http://schemas.openxmlformats.org/drawingml/2006/chart">
              <p:cSld>
                <p:bg><p:bgPr><a:blipFill><a:blip r:embed="rBg"/></a:blipFill></p:bgPr></p:bg>
                <p:spTree>
                  <mc:AlternateContent>
                    <mc:Choice Requires="p14">
                      <p:sp>
                        <p:spPr><a:xfrm><a:off x="609600" y="342900"/><a:ext cx="6096000" cy="685800"/></a:xfrm></p:spPr>
                        <p:txBody><a:p><a:r><a:t>Choice Text</a:t></a:r></a:p></p:txBody>
                      </p:sp>
                    </mc:Choice>
                    <mc:Fallback>
                      <p:sp><p:txBody><a:p><a:r><a:t>Ignored Fallback</a:t></a:r></a:p></p:txBody></p:sp>
                    </mc:Fallback>
                  </mc:AlternateContent>
                  <mc:AlternateContent>
                    <mc:Fallback>
                      <p:sp>
                        <p:spPr><a:xfrm><a:off x="609600" y="1028700"/><a:ext cx="6096000" cy="685800"/></a:xfrm></p:spPr>
                        <p:txBody><a:p><a:r><a:t>Fallback Only Text</a:t></a:r></a:p></p:txBody>
                      </p:sp>
                    </mc:Fallback>
                  </mc:AlternateContent>
                  <p:grpSp>
                    <p:grpSpPr><a:xfrm>
                      <a:off x="1219200" y="1371600"/><a:ext cx="6096000" cy="3429000"/>
                      <a:chOff x="0" y="0"/><a:chExt cx="6096000" cy="3429000"/>
                    </a:xfrm></p:grpSpPr>
                    <p:sp>
                      <p:spPr><a:xfrm><a:off x="3048000" y="1714500"/><a:ext cx="3048000" cy="1714500"/></a:xfrm></p:spPr>
                      <p:txBody><a:p><a:r><a:t>Nested Group Child</a:t></a:r></a:p></p:txBody>
                    </p:sp>
                  </p:grpSp>
                  <p:graphicFrame>
                    <p:xfrm><a:off x="609600" y="3429000"/><a:ext cx="6096000" cy="2057400"/></p:xfrm>
                    <a:graphic><a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/table">
                      <a:tbl>
                        <a:tblGrid><a:gridCol w="2000000"/><a:gridCol w="4000000"/><a:gridCol w="2000000"/></a:tblGrid>
                        <a:tr h="370840">
                          <a:tc gridSpan="2"><a:txBody><a:p><a:r><a:t>Merged Header</a:t></a:r></a:p></a:txBody></a:tc>
                          <a:tc hMerge="1"><a:txBody><a:p/></a:txBody></a:tc>
                          <a:tc rowSpan="2"><a:txBody><a:p><a:r><a:t>Tall</a:t></a:r></a:p></a:txBody></a:tc>
                        </a:tr>
                        <a:tr h="370840">
                          <a:tc><a:txBody><a:p><a:r><a:t>A</a:t></a:r></a:p></a:txBody></a:tc>
                          <a:tc><a:txBody><a:p><a:r><a:t>B</a:t></a:r></a:p></a:txBody></a:tc>
                          <a:tc vMerge="1"><a:txBody><a:p/></a:txBody></a:tc>
                        </a:tr>
                      </a:tbl>
                    </a:graphicData></a:graphic>
                  </p:graphicFrame>
                  <p:graphicFrame>
                    <p:xfrm><a:off x="7315200" y="685800"/><a:ext cx="3657600" cy="2743200"/></p:xfrm>
                    <a:graphic><a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/chart">
                      <c:chart r:id="rChart1"/>
                    </a:graphicData></a:graphic>
                  </p:graphicFrame>
                  <p:graphicFrame>
                    <p:xfrm><a:off x="7315200" y="3771900"/><a:ext cx="3657600" cy="2400300"/></p:xfrm>
                    <a:graphic><a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/chart">
                      <c:chart r:id="rChart2"/>
                    </a:graphicData></a:graphic>
                  </p:graphicFrame>
                  <p:pic>
                    <p:nvPicPr><p:cNvPr id="8" name="Cropped"/><p:cNvPicPr/><p:nvPr/></p:nvPicPr>
                    <p:blipFill><a:blip r:embed="rImgLocal"/><a:srcRect l="-10000" t="60000" r="70000" b="60000"/></p:blipFill>
                    <p:spPr><a:xfrm><a:off x="609600" y="5486400"/><a:ext cx="2438400" cy="1028700"/></a:xfrm></p:spPr>
                  </p:pic>
                  <p:pic>
                    <p:nvPicPr><p:cNvPr id="9" name="ExternalPic"/><p:cNvPicPr/><p:nvPr/></p:nvPicPr>
                    <p:blipFill><a:blip r:link="rImgExt"/></p:blipFill>
                    <p:spPr><a:xfrm><a:off x="3048000" y="5486400"/><a:ext cx="2438400" cy="1028700"/></a:xfrm></p:spPr>
                  </p:pic>
                  <p:sp>
                    <p:spPr><a:xfrm><a:off x="609600" y="2057400"/><a:ext cx="3657600" cy="685800"/></a:xfrm></p:spPr>
                    <p:txBody>
                      <a:p><a:r><a:t></a:t></a:r></a:p>
                      <a:p><a:r><a:t>${"X".repeat(10_000)}</a:t></a:r></a:p>
                    </p:txBody>
                  </p:sp>
                </p:spTree>
              </p:cSld>
            </p:sld>
        """.trimIndent()
        val slideRels = """
            <?xml version="1.0" encoding="UTF-8"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rBg" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="../media/bg.png"/>
              <Relationship Id="rImgLocal" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="../media/pic1.png"/>
              <Relationship Id="rImgExt" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="https://example.com/pic.png" TargetMode="External"/>
              <Relationship Id="rChart1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/chart" Target="../charts/chart1.xml"/>
              <Relationship Id="rChart2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/chart" Target="../charts/chart2.xml"/>
            </Relationships>
        """.trimIndent()
        val chart1Xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <c:chartSpace xmlns:c="http://schemas.openxmlformats.org/drawingml/2006/chart"
                          xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
              <c:chart>
                <c:title><c:tx><c:rich><a:p><a:r><a:t>Pipeline Velocity</a:t></a:r></a:p></c:rich></c:tx></c:title>
                <c:plotArea><c:barChart/></c:plotArea>
              </c:chart>
            </c:chartSpace>
        """.trimIndent()
        val chart2Xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <c:chartSpace xmlns:c="http://schemas.openxmlformats.org/drawingml/2006/chart">
              <c:chart><c:plotArea><c:pieChart/></c:plotArea></c:chart>
            </c:chartSpace>
        """.trimIndent()

        val file = createZipFile(
            "matrix.pptx",
            listOf(
                "ppt/presentation.xml" to presentationXml,
                "ppt/slides/slide1.xml" to slideXml,
                "ppt/slides/_rels/slide1.xml.rels" to slideRels,
                "ppt/charts/chart1.xml" to chart1Xml,
                "ppt/charts/chart2.xml" to chart2Xml,
                "ppt/media/bg.png" to "png",
                "ppt/media/pic1.png" to "png"
            )
        )

        val deck = PresentationSlideExtractor.extract(file, maxSlides = 20)
        assertEquals(PptxPreviewPolicy.DEFAULT_SLIDE_WIDTH_EMU, deck.slideWidthEmu)
        assertEquals(PptxPreviewPolicy.DEFAULT_SLIDE_HEIGHT_EMU, deck.slideHeightEmu)
        val slide = deck.slides.single()
        assertEquals("ppt/media/bg.png", slide.backgroundImageEntry)
        val allText = slide.textBoxes.flatMap { it.paragraphs }
        assertTrue(allText.contains("Choice Text"))
        assertFalse(allText.contains("Ignored Fallback"))
        assertTrue(allText.contains("Fallback Only Text"))
        assertTrue(allText.contains("Nested Group Child"))
        assertTrue(allText.any { it.length == 10_000 })

        val nestedBox = slide.textBoxes.first { it.paragraphs.contains("Nested Group Child") }
        assertEquals((1219200f + 3048000f) / 12192000f, nestedBox.bounds.left, 0.01f)
        assertEquals((1371600f + 1714500f) / 6858000f, nestedBox.bounds.top, 0.01f)

        val tbl = slide.tables.single()
        assertEquals(listOf(0.25f, 0.50f, 0.25f), tbl.columnWidthFractions)
        assertEquals(2, tbl.cellSpans[0][0].colSpan)
        assertTrue(tbl.cellSpans[0][1].isMergedContinuation)
        assertEquals(2, tbl.cellSpans[0][2].rowSpan)
        assertTrue(tbl.cellSpans[1][2].isMergedContinuation)

        assertEquals(2, slide.charts.size)
        assertEquals("Pipeline Velocity", slide.charts[0].title)
        assertEquals("Bar Chart", slide.charts[0].chartTypeHint)
        assertEquals("Pie Chart", slide.charts[1].title)

        assertEquals(1, slide.imageElements.size)
        val img = slide.imageElements.single()
        assertEquals("ppt/media/pic1.png", img.mediaEntryPath)
        assertTrue(img.crop.left >= 0f)
        assertTrue(img.crop.left + img.crop.right <= 0.901f)
        assertTrue(img.crop.top + img.crop.bottom <= 0.901f)
    }

    @Test
    fun `handles 120-slide low-ram cap and 0-byte or truncated archives gracefully`() {
        val largeDeckFile = createZipFile(
            name = "125_slides.pptx",
            entries = (1..125).map { n ->
                "ppt/slides/slide$n.xml" to slideXml("Slide $n", listOf("Detail $n"))
            }
        )
        val cappedDeck = PresentationSlideExtractor.extract(
            file = largeDeckFile,
            maxSlides = PptxPreviewPolicy.LOW_RAM_SLIDE_LIMIT
        )
        assertTrue(cappedDeck.truncated)
        assertEquals(PptxPreviewPolicy.LOW_RAM_SLIDE_LIMIT, cappedDeck.slides.size)
        assertEquals(125, cappedDeck.totalSlideCountInArchive)

        val emptyFile = tempFolder.newFile("empty.pptx")
        val emptyResult = PresentationSlideExtractor.extract(emptyFile)
        assertTrue(emptyResult.slides.isEmpty())
        assertTrue(!emptyResult.note.isNullOrBlank())

        val truncatedFile = tempFolder.newFile("truncated.pptx")
        truncatedFile.writeBytes(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x14, 0x00, 0x00))
        val truncatedResult = PresentationSlideExtractor.extract(truncatedFile)
        assertTrue(truncatedResult.slides.isEmpty())
        assertTrue(!truncatedResult.note.isNullOrBlank())
    }

    private fun createZipFile(name: String, entries: List<Pair<String, String>>): File {
        val file = tempFolder.newFile(name)
        ZipOutputStream(file.outputStream()).use { zos ->
            entries.forEach { (entryName, xml) ->
                zos.putNextEntry(ZipEntry(entryName))
                zos.write(xml.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }
        return file
    }

    private fun slideXml(title: String, bullets: List<String>): String {
        val paras = (listOf(title) + bullets).joinToString("") { text ->
            "<a:p><a:r><a:t>$text</a:t></a:r></a:p>"
        }
        return """
            <?xml version="1.0" encoding="UTF-8"?>
            <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                   xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
              <p:cSld><p:spTree><p:sp><p:txBody>$paras</p:txBody></p:sp></p:spTree></p:cSld>
            </p:sld>
        """.trimIndent()
    }

    private fun notesXml(slideNumToken: String, notes: String): String = """
        <?xml version="1.0" encoding="UTF-8"?>
        <p:notes xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                 xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
          <p:cSld><p:spTree><p:sp><p:txBody>
            <a:p><a:r><a:t>$notes</a:t></a:r></a:p>
            <a:p><a:r><a:t>$slideNumToken</a:t></a:r></a:p>
          </p:txBody></p:sp></p:spTree></p:cSld>
        </p:notes>
    """.trimIndent()

    private fun buildTextCharsAtom(text: String): ByteArray =
        buildRecord(recVer = 0, recType = 4000, payload = text.toByteArray(Charsets.UTF_16LE))

    private fun buildTextBytesAtom(text: String): ByteArray =
        buildRecord(recVer = 0, recType = 4008, payload = text.toByteArray(Charset.forName("windows-1252")))

    private fun buildRecord(recVer: Int, recType: Int, payload: ByteArray): ByteArray {
        val buf = ByteBuffer.allocate(8 + payload.size).order(ByteOrder.LITTLE_ENDIAN)
        buf.putShort((recVer and 0x0F).toShort())
        buf.putShort(recType.toShort())
        buf.putInt(payload.size)
        buf.put(payload)
        return buf.array()
    }

    private fun concat(vararg chunks: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        chunks.forEach { out.write(it) }
        return out.toByteArray()
    }
}
