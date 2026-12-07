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
