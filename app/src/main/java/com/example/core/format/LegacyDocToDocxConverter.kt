package com.example.core.format

import com.example.core.io.AtomicFileWriter
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Pure Kotlin converter from extracted legacy `.doc` structure into a minimal, standard-compliant
 * OOXML `.docx` ZIP package so legacy `.doc` documents share the full `docx-preview` paginated
 * reader (60fps double-tap zoom, live scroller, search, A4 print, and layout fit).
 */
object LegacyDocToDocxConverter {

    fun isLegacyWordBinary(file: File): Boolean =
        Ole2CompoundFile.isOle2File(file) || startsWithRtfMagic(file)

    /**
     * Converts a legacy `.doc` [sourceFile] into an OOXML `.docx` package written atomically to
     * [targetDocxFile]. Throws [LegacyDocExtractor.EncryptedDocException] if password protected or
     * [IOException] if damaged/empty.
     */
    @Throws(IOException::class)
    fun convertToDocx(sourceFile: File, targetDocxFile: File): LegacyDocExtractor.ExtractedDoc {
        val extracted = LegacyDocExtractor.extract(sourceFile)
        if (extracted.isEncrypted) {
            throw LegacyDocExtractor.EncryptedDocException(
                "This legacy Word (.doc) file is encrypted or password protected."
            )
        }
        val blocks = extracted.blocks.ifEmpty {
            extracted.paragraphs.map { LegacyDocExtractor.DocBlock.Paragraph(it) }
        }
        if (blocks.isEmpty()) {
            throw IOException("No readable content could be extracted from this .doc file.")
        }

        targetDocxFile.parentFile?.mkdirs()
        AtomicFileWriter.write(targetDocxFile) { out ->
            val zip = ZipOutputStream(out)
            writeEntry(zip, "[Content_Types].xml", CONTENT_TYPES_XML)
            writeEntry(zip, "_rels/.rels", ROOT_RELS_XML)
            writeEntry(zip, "word/_rels/document.xml.rels", DOCUMENT_RELS_XML)
            writeEntry(zip, "word/styles.xml", STYLES_XML)
            writeEntry(zip, "word/document.xml", buildDocumentXml(blocks))
            zip.finish()
            zip.flush()
        }
        return extracted
    }

    internal fun buildDocumentXml(blocks: List<LegacyDocExtractor.DocBlock>): String {
        val sb = StringBuilder(minOf(blocks.size * 128 + 1024, 2 * 1024 * 1024))
        sb.append(
            """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
  <w:body>
"""
        )
        for (block in blocks) {
            when (block) {
                is LegacyDocExtractor.DocBlock.Heading -> {
                    val styleId = when (block.level.coerceIn(1, 3)) {
                        1 -> "Heading1"
                        2 -> "Heading2"
                        else -> "Heading3"
                    }
                    sb.append("""    <w:p><w:pPr><w:pStyle w:val="$styleId"/></w:pPr>""")
                    appendTextRuns(sb, block.text)
                    sb.append("</w:p>\n")
                }
                is LegacyDocExtractor.DocBlock.BulletItem -> {
                    sb.append("""    <w:p><w:pPr><w:pStyle w:val="ListParagraph"/></w:pPr>""")
                    appendTextRuns(sb, "• ${block.text}")
                    sb.append("</w:p>\n")
                }
                is LegacyDocExtractor.DocBlock.Paragraph -> {
                    sb.append("    <w:p>")
                    appendTextRuns(sb, block.text)
                    sb.append("</w:p>\n")
                }
                is LegacyDocExtractor.DocBlock.Table -> {
                    appendTable(sb, block.rows)
                }
            }
        }
        // Standard A4 section properties matching DocxPreview pagination metrics.
        sb.append(
            """    <w:sectPr>
      <w:pgSz w:w="11906" w:h="16838"/>
      <w:pgMar w:top="1440" w:right="1440" w:bottom="1440" w:left="1440"/>
    </w:sectPr>
  </w:body>
</w:document>"""
        )
        return sb.toString()
    }

    private fun appendTable(sb: StringBuilder, rows: List<List<String>>) {
        sb.append(
            """    <w:tbl>
      <w:tblPr>
        <w:tblStyle w:val="TableGrid"/>
        <w:tblW w:w="9000" w:type="dxa"/>
        <w:tblBorders>
          <w:top w:val="single" w:sz="4" w:space="0" w:color="D0CCC4"/>
          <w:left w:val="single" w:sz="4" w:space="0" w:color="D0CCC4"/>
          <w:bottom w:val="single" w:sz="4" w:space="0" w:color="D0CCC4"/>
          <w:right w:val="single" w:sz="4" w:space="0" w:color="D0CCC4"/>
          <w:insideH w:val="single" w:sz="4" w:space="0" w:color="E2DFD7"/>
          <w:insideV w:val="single" w:sz="4" w:space="0" w:color="E2DFD7"/>
        </w:tblBorders>
      </w:tblPr>
"""
        )
        for ((rowIdx, row) in rows.withIndex()) {
            sb.append("      <w:tr>\n")
            for (cell in row) {
                sb.append("        <w:tc><w:tcPr>")
                if (rowIdx == 0) {
                    sb.append("""<w:shd w:val="clear" w:color="auto" w:fill="F3F0EA"/>""")
                }
                sb.append("</w:tcPr><w:p>")
                appendTextRuns(sb, cell, bold = rowIdx == 0)
                sb.append("</w:p></w:tc>\n")
            }
            sb.append("      </w:tr>\n")
        }
        sb.append("    </w:tbl>\n")
    }

    private fun appendTextRuns(sb: StringBuilder, raw: String, bold: Boolean = false) {
        val lines = raw.split('\n')
        for ((idx, line) in lines.withIndex()) {
            if (idx > 0) sb.append("<w:r><w:br/></w:r>")
            val safe = sanitizeAndEscapeXml(line)
            sb.append("<w:r>")
            if (bold) sb.append("<w:rPr><w:b/></w:rPr>")
            sb.append("""<w:t xml:space="preserve">""").append(safe).append("</w:t></w:r>")
        }
    }

    internal fun sanitizeAndEscapeXml(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when {
                ch == '&' -> sb.append("&amp;")
                ch == '<' -> sb.append("&lt;")
                ch == '>' -> sb.append("&gt;")
                ch == '"' -> sb.append("&quot;")
                ch == '\'' -> sb.append("&apos;")
                ch == '\t' || ch == '\n' || ch == '\r' || ch.code >= 0x20 -> {
                    if (ch.code !in 0xD800..0xDFFF && ch.code != 0xFFFE && ch.code != 0xFFFF) {
                        sb.append(ch)
                    }
                }
            }
        }
        return sb.toString()
    }

    private fun writeEntry(zip: ZipOutputStream, name: String, content: String) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(content.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }

    private fun startsWithRtfMagic(file: File): Boolean = runCatching {
        if (!file.isFile || file.length() < 5L) return false
        val head = ByteArray(16)
        val n = file.inputStream().use { it.read(head) }.coerceAtLeast(0)
        String(head, 0, n, Charsets.ISO_8859_1).trimStart().startsWith("{\\rtf")
    }.getOrDefault(false)

    private const val CONTENT_TYPES_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
  <Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/>
</Types>"""

    private const val ROOT_RELS_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
</Relationships>"""

    private const val DOCUMENT_RELS_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
</Relationships>"""

    private const val STYLES_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
  <w:docDefaults>
    <w:rPrDefault>
      <w:rPr>
        <w:rFonts w:ascii="Calibri" w:hAnsi="Calibri"/>
        <w:sz w:val="22"/>
        <w:color w:val="141413"/>
      </w:rPr>
    </w:rPrDefault>
    <w:pPrDefault>
      <w:pPr>
        <w:spacing w:after="160" w:line="276" w:lineRule="auto"/>
      </w:pPr>
    </w:pPrDefault>
  </w:docDefaults>
  <w:style w:type="paragraph" w:default="1" w:styleId="Normal">
    <w:name w:val="Normal"/>
  </w:style>
  <w:style w:type="paragraph" w:styleId="Heading1">
    <w:name w:val="heading 1"/>
    <w:basedOn w:val="Normal"/>
    <w:pPr><w:spacing w:before="240" w:after="120"/></w:pPr>
    <w:rPr><w:b/><w:sz w:val="36"/><w:color w:val="141413"/></w:rPr>
  </w:style>
  <w:style w:type="paragraph" w:styleId="Heading2">
    <w:name w:val="heading 2"/>
    <w:basedOn w:val="Normal"/>
    <w:pPr><w:spacing w:before="200" w:after="100"/></w:pPr>
    <w:rPr><w:b/><w:sz w:val="28"/><w:color w:val="252523"/></w:rPr>
  </w:style>
  <w:style w:type="paragraph" w:styleId="Heading3">
    <w:name w:val="heading 3"/>
    <w:basedOn w:val="Normal"/>
    <w:pPr><w:spacing w:before="160" w:after="80"/></w:pPr>
    <w:rPr><w:b/><w:sz w:val="24"/></w:rPr>
  </w:style>
  <w:style w:type="paragraph" w:styleId="ListParagraph">
    <w:name w:val="List Paragraph"/>
    <w:basedOn w:val="Normal"/>
    <w:pPr><w:ind w:left="480"/><w:spacing w:after="100"/></w:pPr>
  </w:style>
</w:styles>"""
}
