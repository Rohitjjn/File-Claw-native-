package com.example.core.format

import com.example.core.io.EditCopyStorage
import com.example.ui.preview.docx.DocxCacheManager
import com.example.ui.preview.docx.DocxDocumentLoader
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LegacyDocExtractorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun extractFromWordDocumentStream_recoversTextParagraphs() {
        val stream = ByteArrayOutputStream()
        val header = ByteArray(512)
        val bb = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        bb.putShort(0xA5EC.toShort()) // WordDocument magic
        bb.position(24)
        bb.putInt(100) // ccpText
        stream.write(header)

        val p1 = "First executive summary paragraph.\r"
        val p2 = "Second paragraph with key findings.\r"

        for (ch in p1) {
            stream.write(ch.code and 0xFF)
            stream.write((ch.code shr 8) and 0xFF)
        }
        for (ch in p2) {
            stream.write(ch.code and 0xFF)
            stream.write((ch.code shr 8) and 0xFF)
        }

        val extracted = LegacyDocExtractor.extractFromWordDocumentStream(stream.toByteArray(), "memo.doc")

        assertEquals("memo.doc", extracted.title)
        assertTrue(extracted.paragraphs.isNotEmpty())
        assertTrue("Should extract first paragraph", extracted.text.contains("First executive summary paragraph"))
        assertTrue("Should extract second paragraph", extracted.text.contains("Second paragraph with key findings"))
    }

    @Test
    fun extract_fullOle2WithMiniFatAndPieceTable_extractsMixedRunsTablesAndFields() {
        // Builds a genuine OLE2 CFB (< 4096B streams live inside MiniFAT/MiniStream!)
        val cp1252Run = ("Project Overview\r• First bullet item\rCol A\u0007Col B\u0007\r" +
            "\u0013 HYPERLINK \"https://example.com\" \u0014Click Here\u0015").toByteArray(java.nio.charset.Charset.forName("windows-1252"))
        val utf16Suffix = "\rनमस्ते File Claw\r"
        val utf16Bytes = utf16Suffix.toByteArray(Charsets.UTF_16LE)

        val fibSize = 900
        val cp1252Offset = fibSize
        val utf16Offset = fibSize + cp1252Run.size
        val wordDoc = ByteArray(utf16Offset + utf16Bytes.size)
        System.arraycopy(cp1252Run, 0, wordDoc, cp1252Offset, cp1252Run.size)
        System.arraycopy(utf16Bytes, 0, wordDoc, utf16Offset, utf16Bytes.size)

        // Build FIB in WordDocument stream
        val totalChars = cp1252Run.size + utf16Suffix.length
        val wb = ByteBuffer.wrap(wordDoc).order(ByteOrder.LITTLE_ENDIAN)
        wb.putShort(0, 0xA5EC.toShort())
        wb.putShort(2, 0x00C1.toShort())
        wb.putShort(10, 0x0200.toShort()) // use 1Table stream
        wb.putShort(32, 14) // csw
        val fibRgLwCountOffset = 34 + 14 * 2 // 62
        wb.putShort(fibRgLwCountOffset, 22) // cslw
        wb.putInt(fibRgLwCountOffset + 2 + 12, totalChars) // ccpText
        val fibRgFcLcbCountOffset = fibRgLwCountOffset + 2 + 22 * 4 // 152
        wb.putShort(fibRgFcLcbCountOffset, 93) // cbRgFcLcb
        val fcLcbStart = fibRgFcLcbCountOffset + 2 // 154

        // Build 1Table Clx (Pcdt 0x02 + PlcPcd with 2 pieces)
        val plcPcdSize = 4 * 3 + 8 * 2 // 3 CPs + 2 PCDs = 28 bytes
        val table1 = ByteArray(5 + plcPcdSize)
        val tb = ByteBuffer.wrap(table1).order(ByteOrder.LITTLE_ENDIAN)
        tb.put(0, 0x02) // ClxtPcdt
        tb.putInt(1, plcPcdSize)
        tb.putInt(5, 0)
        tb.putInt(9, cp1252Run.size)
        tb.putInt(13, totalChars)
        // PCD 0 (compressed Windows-1252: fc = offset * 2 | 0x40000000)
        tb.putInt(17 + 2, (cp1252Offset shl 1) or 0x40000000)
        // PCD 1 (uncompressed UTF-16LE: fc = byte offset)
        tb.putInt(25 + 2, utf16Offset)

        val clxOffset = fcLcbStart + 33 * 8
        wb.putInt(clxOffset, 0)
        wb.putInt(clxOffset + 4, table1.size)

        val docFile = tempFolder.newFile("mini_stream_report.doc")
        writeOle2File(
            target = docFile,
            streams = listOf("WordDocument" to wordDoc, "1Table" to table1),
            forceMiniFat = true
        )

        val extracted = LegacyDocExtractor.extract(docFile)

        assertFalse(extracted.isEncrypted)
        assertTrue(extracted.paragraphs.any { it.contains("Project Overview") })
        assertTrue(extracted.blocks.any { it is LegacyDocExtractor.DocBlock.Heading && it.text == "Project Overview" })
        assertTrue(extracted.blocks.any { it is LegacyDocExtractor.DocBlock.BulletItem && it.text == "First bullet item" })
        val tableBlock = extracted.blocks.filterIsInstance<LegacyDocExtractor.DocBlock.Table>().firstOrNull()
        assertTrue("Expected extracted Word table", tableBlock != null && tableBlock.rows.first() == listOf("Col A", "Col B"))
        assertTrue("Should preserve visible hyperlink text", extracted.text.contains("Click Here"))
        assertFalse("Should strip raw field instruction", extracted.text.contains("HYPERLINK"))
        assertTrue("Should decode UTF-16LE Hindi run", extracted.text.contains("नमस्ते File Claw"))

        // Convert to OOXML DOCX & validate via DocxDocumentLoader + DocxCacheManager
        val cache = DocxCacheManager(File(tempFolder.root, "docx_cache"))
        val loader = DocxDocumentLoader(cache)
        val first = loader.prepare(docFile)
        val second = loader.prepare(docFile)

        assertFalse(first.cacheHit)
        assertTrue(second.cacheHit)
        ZipFile(first.file).use { zip ->
            val xml = zip.getInputStream(zip.getEntry("word/document.xml")).bufferedReader().readText()
            assertTrue(xml.contains("Project Overview"))
            assertTrue(xml.contains("नमस्ते File Claw"))
            assertTrue(xml.contains("<w:tbl>"))
        }
    }

    @Test
    fun extract_encryptedDoc_throwsExplicitErrorInsteadOfSilentSuccess() {
        val wordDoc = ByteArray(600)
        val wb = ByteBuffer.wrap(wordDoc).order(ByteOrder.LITTLE_ENDIAN)
        wb.putShort(0, 0xA5EC.toShort())
        wb.putShort(10, 0x0100.toShort()) // fEncrypted flag

        val encryptedFile = tempFolder.newFile("locked.doc")
        writeOle2File(encryptedFile, listOf("WordDocument" to wordDoc, "1Table" to ByteArray(64)))

        val extracted = LegacyDocExtractor.extract(encryptedFile)
        assertTrue(extracted.isEncrypted)

        val loader = DocxDocumentLoader(DocxCacheManager(File(tempFolder.root, "docx_cache")))
        val error = runCatching { loader.prepare(encryptedFile) }.exceptionOrNull()
        assertTrue(error is DocxDocumentLoader.LoadException)
        assertEquals(
            DocxDocumentLoader.FailureCode.INVALID_OR_ENCRYPTED_PACKAGE,
            (error as DocxDocumentLoader.LoadException).code
        )
    }

    @Test
    fun extract_rtfDisguisedAsDoc_convertsCleanly() {
        val rtfDoc = tempFolder.newFile("legacy_export.doc")
        rtfDoc.writeText("{\\rtf1\\ansi{\\b Annual Summary}\\par Quarter revenue grew 24%.\\par}")

        val loader = DocxDocumentLoader(DocxCacheManager(File(tempFolder.root, "docx_cache")))
        val prepared = loader.prepare(rtfDoc)
        assertTrue(prepared.file.isFile)
        ZipFile(prepared.file).use { zip ->
            val xml = zip.getInputStream(zip.getEntry("word/document.xml")).bufferedReader().readText()
            assertTrue(xml.contains("Annual Summary"))
            assertTrue(xml.contains("Quarter revenue grew 24%"))
        }
    }

    @Test
    fun heavyMultiParagraphDoc_convertsAndRespects25MiBLimit() {
        // Heavy valid .doc with 600 paragraphs
        val body = buildString {
            repeat(600) { idx ->
                append("Section paragraph number $idx with structured telemetry and formatting.\r")
            }
        }
        val bodyBytes = body.toByteArray(Charsets.ISO_8859_1)
        val fibSize = 900
        val wordDoc = ByteArray(fibSize + bodyBytes.size)
        System.arraycopy(bodyBytes, 0, wordDoc, fibSize, bodyBytes.size)
        val wb = ByteBuffer.wrap(wordDoc).order(ByteOrder.LITTLE_ENDIAN)
        wb.putShort(0, 0xA5EC.toShort())
        wb.putShort(10, 0x0200.toShort())
        wb.putShort(32, 14)
        wb.putShort(62, 22)
        wb.putInt(62 + 14, bodyBytes.size)
        wb.putShort(152, 93)

        val plcPcdSize = 4 * 2 + 8
        val table1 = ByteArray(5 + plcPcdSize)
        val tb = ByteBuffer.wrap(table1).order(ByteOrder.LITTLE_ENDIAN)
        tb.put(0, 0x02)
        tb.putInt(1, plcPcdSize)
        tb.putInt(5, 0)
        tb.putInt(9, bodyBytes.size)
        tb.putInt(13 + 2, (fibSize shl 1) or 0x40000000)

        val clxOffset = 154 + 33 * 8
        wb.putInt(clxOffset, 0)
        wb.putInt(clxOffset + 4, table1.size)

        val heavyDoc = tempFolder.newFile("heavy_600.doc")
        writeOle2File(heavyDoc, listOf("WordDocument" to wordDoc, "1Table" to table1))

        val cache = DocxCacheManager(File(tempFolder.root, "docx_cache"))
        val loader = DocxDocumentLoader(cache)
        val prepared = loader.prepare(heavyDoc)
        val recovered = DocxExtractor.extractText(prepared.file)
        assertEquals(600, recovered.paragraphs.size)

        // > 25 MiB .doc file must be rejected cleanly via FILE_TOO_LARGE
        val oversizedDoc = tempFolder.newFile("oversized.doc")
        RandomAccessFile(oversizedDoc, "rw").use {
            it.setLength(DocxPreviewPolicy.MAX_FORMATTED_PREVIEW_BYTES + 1024L)
        }
        val limitError = runCatching { loader.prepare(oversizedDoc) }.exceptionOrNull()
        assertTrue(limitError is DocxDocumentLoader.LoadException)
        assertEquals(
            DocxDocumentLoader.FailureCode.FILE_TOO_LARGE,
            (limitError as DocxDocumentLoader.LoadException).code
        )
    }

    @Test
    fun corruptAndForgedSizeOle2Files_failGracefullyWithoutOom() {
        // Corrupt header with forged 29 MiB streamSize inside a tiny 2 KiB file
        val forged = tempFolder.newFile("forged_size.doc")
        val bytes = ByteArray(2048)
        System.arraycopy(byteArrayOf(
            0xD0.toByte(), 0xCF.toByte(), 0x11.toByte(), 0xE0.toByte(),
            0xA1.toByte(), 0xB1.toByte(), 0x1A.toByte(), 0xE1.toByte()
        ), 0, bytes, 0, 8)
        val hb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        hb.putShort(26, 3) // v3
        hb.putShort(30, 9) // 512-byte sectors
        hb.putShort(32, 6)
        hb.putInt(44, 1) // 1 FAT sector -> sector 0
        hb.putInt(48, 1) // dir start -> sector 1
        hb.putInt(56, 4096)
        hb.putInt(60, -2)
        hb.putInt(68, -2)
        hb.putInt(76, 0) // FAT at sector 0
        // FAT sector 0 (file offset 512): cyclic pointer 0 -> 1 -> 2 -> 0
        hb.putInt(512 + 0, -2)
        hb.putInt(512 + 4, 2)
        hb.putInt(512 + 8, 2) // self loop cycle!
        // Dir sector 1 (file offset 1024): entry 0 "WordDocument" claiming 29_000_000 bytes
        val name = "WordDocument"
        for (i in name.indices) {
            hb.putShort(1024 + i * 2, name[i].code.toShort())
        }
        hb.putShort(1024 + 64, ((name.length + 1) * 2).toShort())
        hb.put(1024 + 66, 2) // stream
        hb.putInt(1024 + 116, 2) // startSector = 2 (self-loop!)
        hb.putLong(1024 + 120, 29_000_000L)

        forged.writeBytes(bytes)

        val stream = Ole2CompoundFile.open(forged).use { it.openStream("WordDocument") }
        assertTrue(stream != null && stream.size <= forged.length())

        val loader = DocxDocumentLoader(DocxCacheManager(File(tempFolder.root, "docx_cache")))
        val corruptErr = runCatching { loader.prepare(forged) }.exceptionOrNull()
        assertTrue(corruptErr is DocxDocumentLoader.LoadException)
        assertEquals(
            DocxDocumentLoader.FailureCode.INVALID_OR_ENCRYPTED_PACKAGE,
            (corruptErr as DocxDocumentLoader.LoadException).code
        )
    }

    /** Minimal spec-compliant OLE2 writer supporting both FAT streams and MiniFAT (<4096B) streams. */
    private fun writeOle2File(
        target: File,
        streams: List<Pair<String, ByteArray>>,
        forceMiniFat: Boolean = false
    ) {
        val sectorSize = 512
        val miniSectorSize = 64
        val cutoff = 4096
        val useMini = forceMiniFat && streams.all { it.second.size < cutoff }

        val sectors = mutableListOf<ByteArray>()
        val fat = mutableListOf<Int>()

        fun allocSector(data: ByteArray = ByteArray(sectorSize)): Int {
            sectors.add(data.copyOf(sectorSize))
            fat.add(-1)
            return sectors.lastIndex
        }

        fun writeRegularChain(bytes: ByteArray): Int {
            if (bytes.isEmpty()) return -2
            val count = (bytes.size + sectorSize - 1) / sectorSize
            val start = sectors.size
            var prev = -1
            for (i in 0 until count) {
                val slice = bytes.copyOfRange(i * sectorSize, minOf(bytes.size, (i + 1) * sectorSize))
                val idx = allocSector(slice)
                if (prev >= 0) fat[prev] = idx
                prev = idx
            }
            fat[prev] = -2
            return start
        }

        val miniFatEntries = mutableListOf<Int>()
        val miniStreamOut = ByteArrayOutputStream()
        val entryMeta = mutableListOf<Triple<String, Int, Long>>() // name, startSec, size

        if (useMini) {
            for ((name, data) in streams) {
                if (data.isEmpty()) {
                    entryMeta.add(Triple(name, -2, 0L))
                    continue
                }
                val startMini = miniFatEntries.size
                val chunks = (data.size + miniSectorSize - 1) / miniSectorSize
                for (c in 0 until chunks) {
                    val buf = ByteArray(miniSectorSize)
                    val from = c * miniSectorSize
                    val len = minOf(miniSectorSize, data.size - from)
                    System.arraycopy(data, from, buf, 0, len)
                    miniStreamOut.write(buf)
                    val idx = miniFatEntries.size
                    miniFatEntries.add(if (c + 1 < chunks) idx + 1 else -2)
                }
                entryMeta.add(Triple(name, startMini, data.size.toLong()))
            }
        } else {
            for ((name, data) in streams) {
                val start = writeRegularChain(data)
                entryMeta.add(Triple(name, start, data.size.toLong()))
            }
        }

        val miniStreamBytes = miniStreamOut.toByteArray()
        val miniStreamStart = if (useMini && miniStreamBytes.isNotEmpty()) writeRegularChain(miniStreamBytes) else -2

        val miniFatStart = if (useMini && miniFatEntries.isNotEmpty()) {
            val mfBuf = ByteBuffer.allocate(((miniFatEntries.size + 127) / 128) * sectorSize)
                .order(ByteOrder.LITTLE_ENDIAN)
            miniFatEntries.forEach { mfBuf.putInt(it) }
            while (mfBuf.hasRemaining()) mfBuf.putInt(-1)
            writeRegularChain(mfBuf.array())
        } else -2

        // Directory sector (1 root + up to 3 stream entries fits in 1 512B sector = 4 entries * 128B)
        val dirBuf = ByteBuffer.allocate(sectorSize).order(ByteOrder.LITTLE_ENDIAN)
        fun writeDirEntry(index: Int, name: String, type: Int, startSec: Int, size: Long) {
            val base = index * 128
            for (c in name.indices) {
                dirBuf.putShort(base + c * 2, name[c].code.toShort())
            }
            dirBuf.putShort(base + 64, ((name.length + 1) * 2).toShort())
            dirBuf.put(base + 66, type.toByte())
            dirBuf.putInt(base + 116, startSec)
            dirBuf.putLong(base + 120, size)
        }
        writeDirEntry(0, "Root Entry", 5, miniStreamStart, miniStreamBytes.size.toLong())
        entryMeta.forEachIndexed { idx, (name, start, sz) ->
            writeDirEntry(idx + 1, name, 2, start, sz)
        }
        val dirStart = writeRegularChain(dirBuf.array())

        // Allocate FAT sector(s) to hold `fat` + themselves
        val fatSectorCount = maxOf(1, (fat.size + 127) / 128)
        val fatSectorIds = (0 until fatSectorCount).map {
            val sec = allocSector()
            fat[sec] = -3 // FATSECT
            sec
        }
        for ((i, secId) in fatSectorIds.withIndex()) {
            val fb = ByteBuffer.allocate(sectorSize).order(ByteOrder.LITTLE_ENDIAN)
            val baseIdx = i * 128
            for (j in 0 until 128) {
                val entry = if (baseIdx + j < fat.size) fat[baseIdx + j] else -1
                fb.putInt(entry)
            }
            sectors[secId] = fb.array()
        }

        // Write 512B OLE2 Header
        val header = ByteBuffer.allocate(512).order(ByteOrder.LITTLE_ENDIAN)
        header.put(byteArrayOf(
            0xD0.toByte(), 0xCF.toByte(), 0x11.toByte(), 0xE0.toByte(),
            0xA1.toByte(), 0xB1.toByte(), 0x1A.toByte(), 0xE1.toByte()
        ))
        header.putShort(24, 0x003E) // minor
        header.putShort(26, 3)      // v3
        header.putShort(28, 0xFFFE.toShort())
        header.putShort(30, 9)      // 512B sector shift
        header.putShort(32, 6)      // 64B mini-sector shift
        header.putInt(44, fatSectorIds.size)
        header.putInt(48, dirStart)
        header.putInt(56, cutoff)
        header.putInt(60, miniFatStart)
        header.putInt(64, if (miniFatStart >= 0) 1 else 0)
        header.putInt(68, -2) // first DIFAT
        header.putInt(72, 0)
        for (i in 0 until 109) {
            header.putInt(76 + i * 4, if (i < fatSectorIds.size) fatSectorIds[i] else -1)
        }

        target.outputStream().use { out ->
            out.write(header.array())
            for (s in sectors) out.write(s)
        }
    }
}
