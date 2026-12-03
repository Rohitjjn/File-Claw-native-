package com.example.utils

import com.example.core.format.FormatDetector
import com.example.core.format.PdfCanvasDimensionPolicy
import com.example.core.format.PdfDocumentValidator
import com.example.core.format.PdfRenderBudgetPolicy
import com.example.core.format.PdfRotationPolicy
import java.io.ByteArrayOutputStream
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Stress & failure-mode tests covering heavy multi-page PDF range transport, memory/canvas
 * budgeting, scrubber continuous fraction math, and broken/empty/corrupt PDF pre-flight handling.
 */
class PdfStressAndErrorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `heavy 120-page PDF validates cleanly and streams accurate range slices across chunks`() {
        val heavyPdf = buildSyntheticMultiPagePdf("heavy_120_pages.pdf", pageCount = 120, fillerBytesPerPage = 3_000)
        assertTrue("Synthetic 120-page PDF exceeds 256 KiB range threshold", heavyPdf.length() > 262_144L)
        assertEquals("pdf", FormatDetector.detect(heavyPdf).spec.id)

        val validation = PdfDocumentValidator.validate(heavyPdf)
        assertTrue("Valid heavy PDF passes pre-flight validation", validation.isValid)
        assertNull(validation.errorMessage)

        val rawBytes = heavyPdf.readBytes()
        val firstChunk = PdfRangeResponder.openSliceStream(heavyPdf, 0L, 65_535L)
        assertNotNull(firstChunk)
        assertArrayEquals(rawBytes.copyOfRange(0, 65_536), firstChunk!!.first.use { it.readBytes() })

        val midOffset = 180_000L
        val midChunk = PdfRangeResponder.openSliceStream(heavyPdf, midOffset, midOffset + 65_535L)
        assertNotNull(midChunk)
        assertArrayEquals(
            rawBytes.copyOfRange(midOffset.toInt(), (midOffset + 65_536).toInt()),
            midChunk!!.first.use { it.readBytes() }
        )

        val tailStart = (rawBytes.size - 16_384).toLong()
        val tailChunk = PdfRangeResponder.openSliceStream(heavyPdf, tailStart, rawBytes.size + 10_000L)
        assertNotNull(tailChunk)
        assertEquals(16_384L, tailChunk!!.second)
        assertArrayEquals(rawBytes.copyOfRange(tailStart.toInt(), rawBytes.size), tailChunk.first.use { it.readBytes() })
    }

    @Test
    fun `broken missing empty binary-garbage and disguised-text PDFs fail gracefully`() {
        val missing = File(tempFolder.root, "missing.pdf")
        assertFalse(PdfDocumentValidator.validate(missing).isValid)
        assertNotNull(PdfDocumentValidator.validate(missing).errorMessage)

        val empty = tempFolder.newFile("empty.pdf")
        assertFalse(PdfDocumentValidator.validate(empty).isValid)
        assertTrue(PdfDocumentValidator.validate(empty).errorMessage!!.contains("empty", ignoreCase = true))

        val garbage = tempFolder.newFile("corrupt.pdf").apply {
            writeBytes(ByteArray(4096) { i -> ((i * 53 + 11) and 0xFF).toByte() })
        }
        assertFalse(PdfDocumentValidator.validate(garbage).isValid)
        assertNull(PdfRangeResponder.openSliceStream(empty, 0L, 1024L))

        val disguisedText = tempFolder.newFile("not_a_pdf.pdf").apply {
            writeText("Hello this is plain text with a pdf extension")
        }
        assertFalse(PdfDocumentValidator.validate(disguisedText).isValid)

        val junkPrefixedPdf = tempFolder.newFile("junk_prefix.pdf").apply {
            writeBytes(("BOM_JUNK\n%PDF-1.7\n%...".toByteArray()))
        }
        assertTrue("PDF spec allows junk prefix before %PDF-", PdfDocumentValidator.validate(junkPrefixedPdf).isValid)
    }

    @Test
    fun `render budget and canvas policy keep heavy high-dpi pages bounded without blank canvases`() {
        val lowRamBudget = PdfRenderBudgetPolicy.totalCanvasBytes(isLowRamDevice = true, memoryClassMb = 128)
        val highRamBudget = PdfRenderBudgetPolicy.totalCanvasBytes(isLowRamDevice = false, memoryClassMb = 512)
        assertTrue(highRamBudget >= lowRamBudget)

        val scaledDownRatio = PdfCanvasDimensionPolicy.renderRatio(
            viewportWidthCss = 2400.0,
            viewportHeightCss = 3600.0,
            desiredRatio = 8.0,
            pixelBudget = 12_000_000.0,
            maxRatio = 8.0
        )
        val (backingW, backingH) = PdfCanvasDimensionPolicy.backingDimensions(2400.0, 3600.0, scaledDownRatio)
        assertTrue("Oversized zoomed canvas ratio must be clamped cleanly: $scaledDownRatio", scaledDownRatio < 8.0 && scaledDownRatio > 0.0)
        assertTrue("Backing dimensions stay within 8192px cap", backingW <= 8192 && backingH <= 8192)
        assertEquals(66, PdfRotationPolicy.pageFromFraction(0.55f, 120))
    }

    private fun buildSyntheticMultiPagePdf(name: String, pageCount: Int, fillerBytesPerPage: Int): File {
        val file = tempFolder.newFile(name)
        val out = ByteArrayOutputStream()
        val offsets = mutableListOf<Int>()
        fun writeAscii(s: String) {
            out.write(s.toByteArray(Charsets.US_ASCII))
        }
        writeAscii("%PDF-1.4\n")

        // 1: Catalog
        offsets += out.size()
        writeAscii("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")

        // 2: Pages
        val kidRefs = (0 until pageCount).joinToString(" ") { idx -> "${3 + idx * 2} 0 R" }
        offsets += out.size()
        writeAscii("2 0 obj\n<< /Type /Pages /Kids [$kidRefs] /Count $pageCount >>\nendobj\n")

        val streamFiller = "BT /F1 12 Tf 72 720 Td (Heavy PDF stress page payload) Tj ET\n" +
            "% " + "X".repeat(fillerBytesPerPage) + "\n"
        val streamLen = streamFiller.toByteArray(Charsets.US_ASCII).size

        for (i in 0 until pageCount) {
            val pageObj = 3 + i * 2
            val contentObj = pageObj + 1
            offsets += out.size()
            writeAscii("$pageObj 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Contents $contentObj 0 R >>\nendobj\n")
            offsets += out.size()
            writeAscii("$contentObj 0 obj\n<< /Length $streamLen >>\nstream\n$streamFiller\nendstream\nendobj\n")
        }

        val xrefOffset = out.size()
        writeAscii("xref\n0 ${offsets.size + 1}\n")
        writeAscii("0000000000 65535 f \n")
        for (offset in offsets) {
            writeAscii("%010d 00000 n \n".format(offset))
        }
        writeAscii("trailer\n<< /Size ${offsets.size + 1} /Root 1 0 R >>\nstartxref\n$xrefOffset\n%%EOF\n")
        file.writeBytes(out.toByteArray())
        return file
    }
}
