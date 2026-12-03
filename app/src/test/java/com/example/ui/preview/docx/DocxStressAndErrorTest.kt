package com.example.ui.preview.docx

import com.example.core.format.DocxExtractor
import com.example.core.format.FormatDetector
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Stress & failure-mode tests for heavy richly formatted DOCX files, corrupt/truncated/encrypted
 * broken DOCX inputs, and orphan/LRU cache management.
 */
class DocxStressAndErrorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `heavy multi-section styled table and embedded-media docx validates caches and extracts cleanly`() {
        val heavyDocx = buildHeavyFormattedDocx(
            fileName = "heavy_formatted_report.docx",
            sectionCount = 10,
            paragraphsPerSection = 250
        )
        assertTrue("Generated heavy DOCX should be large on disk", heavyDocx.length() > 50_000L)
        assertEquals("docx", FormatDetector.detect(heavyDocx).spec.id)

        val cacheDir = File(tempFolder.root, "docx_cache")
        val cacheManager = DocxCacheManager(cacheDir)
        val loader = DocxDocumentLoader(cacheManager)

        val firstPrepared = loader.prepare(heavyDocx)
        val secondPrepared = loader.prepare(heavyDocx)

        assertFalse("First open populates cache", firstPrepared.cacheHit)
        assertTrue("Second open hits cache cleanly", secondPrepared.cacheHit)
        assertEquals(heavyDocx.length(), secondPrepared.sourceBytes)
        assertTrue("Cache size matches stored DOCX plus metadata", cacheManager.cacheSizeBytes() >= heavyDocx.length())

        val extracted = DocxExtractor.extractText(secondPrepared.file)
        assertTrue("All heavy sections recovered", extracted.paragraphCount >= 1000)
        assertTrue("Word count is substantial", extracted.wordCount > 10_000)
        assertFalse("Heavy valid document under 8MiB XML stays untruncated", extracted.truncated)
    }

    @Test
    fun `broken corrupt empty truncated and missing-part docx files return readable LoadException`() {
        val cacheDir = File(tempFolder.root, "docx_cache")
        val loader = DocxDocumentLoader(DocxCacheManager(cacheDir))

        // 1. Missing file
        val missing = File(tempFolder.root, "missing.docx")
        val missingErr = runCatching { loader.prepare(missing) }.exceptionOrNull() as? DocxDocumentLoader.LoadException
        assertEquals(DocxDocumentLoader.FailureCode.MISSING_FILE, missingErr?.code)

        // 2. Zero-byte empty file
        val empty = tempFolder.newFile("empty.docx")
        val emptyErr = runCatching { loader.prepare(empty) }.exceptionOrNull() as? DocxDocumentLoader.LoadException
        assertEquals(DocxDocumentLoader.FailureCode.EMPTY_FILE, emptyErr?.code)

        // 3. Random garbage pretending to be DOCX
        val garbage = tempFolder.newFile("garbage.docx").apply {
            writeBytes(ByteArray(2048) { idx -> (idx * 37 xor 0x5A).toByte() })
        }
        val garbageErr = runCatching { loader.prepare(garbage) }.exceptionOrNull() as? DocxDocumentLoader.LoadException
        assertEquals(DocxDocumentLoader.FailureCode.INVALID_OR_ENCRYPTED_PACKAGE, garbageErr?.code)

        // 4. Truncated ZIP archive
        val valid = buildHeavyFormattedDocx("valid_to_truncate.docx", sectionCount = 1, paragraphsPerSection = 10)
        val validBytes = valid.readBytes()
        val truncated = tempFolder.newFile("truncated.docx").apply {
            writeBytes(validBytes.copyOf(validBytes.size / 2))
        }
        val truncatedErr = runCatching { loader.prepare(truncated) }.exceptionOrNull() as? DocxDocumentLoader.LoadException
        assertEquals(DocxDocumentLoader.FailureCode.INVALID_OR_ENCRYPTED_PACKAGE, truncatedErr?.code)

        // 5. ZIP missing word/document.xml (e.g. encrypted package / stripped OOXML)
        val missingDocXml = tempFolder.newFile("missing_doc_xml.docx")
        ZipOutputStream(missingDocXml.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("[Content_Types].xml"))
            zip.write("<Types/>".toByteArray())
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("EncryptionInfo"))
            zip.write(ByteArray(32) { 1 })
            zip.closeEntry()
        }
        val missingXmlErr = runCatching { loader.prepare(missingDocXml) }.exceptionOrNull() as? DocxDocumentLoader.LoadException
        assertEquals(DocxDocumentLoader.FailureCode.INVALID_OR_ENCRYPTED_PACKAGE, missingXmlErr?.code)

        // Corrupt preparations must never leave dirty entries in the DOCX cache.
        val lingeringEntries = cacheDir.listFiles { f -> f.isFile && f.extension == "docx" }.orEmpty()
        assertEquals(0, lingeringEntries.size)
    }

    @Test
    fun `docx cache prune removes orphan metadata and stale temporary files`() {
        val cacheDir = File(tempFolder.root, "docx_cache").apply { mkdirs() }
        val staleTemp = File(cacheDir, "deadbeef.tmp").apply {
            writeText("partial")
            setLastModified(System.currentTimeMillis() - 600_000L)
        }
        val staleMetaTemp = File(cacheDir, "deadbeef.meta.tmp").apply {
            writeText("123:456")
            setLastModified(System.currentTimeMillis() - 600_000L)
        }
        val orphanMeta = File(cacheDir, "no_matching_docx.meta").apply {
            writeText("999:999")
        }

        val cache = DocxCacheManager(cacheDir)
        val valid = buildHeavyFormattedDocx("cached.docx", sectionCount = 1, paragraphsPerSection = 5)
        cache.getOrCopy(valid)
        cache.prune()

        assertFalse("Orphan .meta file removed", orphanMeta.exists())
        assertFalse("Stale .tmp file removed", staleTemp.exists())
        assertFalse("Stale .meta.tmp file removed", staleMetaTemp.exists())
        assertTrue("Valid cache entry still present", cacheDir.listFiles { f -> f.extension == "docx" }?.size == 1)
    }

    private fun buildHeavyFormattedDocx(
        fileName: String,
        sectionCount: Int,
        paragraphsPerSection: Int
    ): File {
        val target = tempFolder.newFile(fileName)
        val xml = buildString(128_000) {
            append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            append("""<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><w:body>""")
            for (s in 1..sectionCount) {
                append("""<w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:rPr><w:b/><w:color w:val="1B4965"/></w:rPr><w:t>Section $s Heavy Layout Test</w:t></w:r></w:p>""")
                append("""<w:tbl><w:tr><w:tc><w:p><w:r><w:t>Column A-$s</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>Column B-$s</w:t></w:r></w:p></w:tc></w:tr></w:tbl>""")
                for (p in 1..paragraphsPerSection) {
                    val token = ((s * 7919 + p * 104729) xor 0x5A5A5A5).toUInt().toString(16)
                    val words = "$token-$p-${s * p} ".repeat(4)
                    append("""<w:p><w:r><w:rPr><w:i/></w:rPr><w:t xml:space="preserve">Section $s item $p $words formatted table &amp; typography payload. </w:t></w:r></w:p>""")
                }
                if (s < sectionCount) {
                    append("""<w:p><w:r><w:br w:type="page"/></w:r></w:p>""")
                }
            }
            append("""<w:sectPr><w:pgSz w:w="11906" w:h="16838"/></w:sectPr></w:body></w:document>""")
        }
        val contentTypes = """<?xml version="1.0" encoding="UTF-8"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="xml" ContentType="application/xml"/><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="png" ContentType="image/png"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/></Types>"""
        val stylesXml = """<?xml version="1.0" encoding="UTF-8"?><w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:style w:type="paragraph" w:styleId="Heading1"><w:name w:val="heading 1"/><w:rPr><w:b/><w:sz w:val="32"/></w:rPr></w:style></w:styles>"""
        val mediaBlob = ByteArray(64 * 1024).also { buf ->
            java.util.Random(42L).nextBytes(buf)
            val pngSig = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
            pngSig.copyInto(buf, 0)
        }
        ZipOutputStream(target.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("[Content_Types].xml"))
            zip.write(contentTypes.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("word/document.xml"))
            zip.write(xml.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("word/styles.xml"))
            zip.write(stylesXml.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("word/media/image1.png"))
            zip.write(mediaBlob)
            zip.closeEntry()
        }
        return target
    }
}
