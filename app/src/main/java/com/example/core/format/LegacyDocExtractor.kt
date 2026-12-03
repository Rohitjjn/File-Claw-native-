package com.example.core.format

import com.example.core.text.RtfExtractor
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset

/**
 * Pure Kotlin extractor for legacy Word 97–2003 (.doc) binary documents ([MS-DOC]).
 *
 * Reads the File Information Block (FIB) + `1Table`/`0Table` `Clx`/`PlcPcd` piece table so both
 * Windows-1252 compressed runs and UTF-16LE runs appear in exact document reading order, including
 * headings, bulleted lists, and Word binary tables (`\u0007` cell delimiters). Falls back safely to
 * heuristic scan or RTF extraction when a piece table is missing or simplified.
 */
object LegacyDocExtractor {

    const val MAX_EXTRACTED_CHARS = 2_000_000
    const val MAX_EXTRACTED_BLOCKS = 25_000

    private val CP1252: Charset = runCatching { Charset.forName("windows-1252") }
        .getOrElse { Charsets.ISO_8859_1 }

    sealed class DocBlock {
        data class Heading(val level: Int, val text: String) : DocBlock()
        data class Paragraph(val text: String) : DocBlock()
        data class BulletItem(val text: String) : DocBlock()
        data class Table(val rows: List<List<String>>) : DocBlock()
    }

    data class ExtractedDoc(
        val title: String,
        val text: String,
        val paragraphs: List<String>,
        val blocks: List<DocBlock> = emptyList(),
        val isEncrypted: Boolean = false,
        val truncated: Boolean = false
    )

    class EncryptedDocException(message: String) : IOException(message)

    fun extract(file: File): ExtractedDoc {
        if (!file.isFile || !file.canRead() || file.length() <= 0L) {
            return ExtractedDoc(file.name, "", emptyList())
        }

        // Check for RTF saved with .doc extension (common in legacy office exports).
        if (looksLikeRtf(file)) {
            val raw = runCatching { file.readText(Charsets.ISO_8859_1) }.getOrNull().orEmpty()
            val plain = RtfExtractor.extract(raw)
            val lines = plain.split(Regex("\\r?\\n")).map { it.trim() }.filter { it.isNotEmpty() }
            val blocks = linesToStructuredBlocks(lines)
            return ExtractedDoc(
                title = file.name,
                text = lines.joinToString("\n\n"),
                paragraphs = lines,
                blocks = blocks
            )
        }

        if (!Ole2CompoundFile.isOle2File(file)) {
            return ExtractedDoc(file.name, "", emptyList())
        }

        Ole2CompoundFile.open(file).use { cfb ->
            val docBytes = cfb.openStream("WordDocument")
                ?: return ExtractedDoc(file.name, "", emptyList())
            if (docBytes.size < 64) {
                return ExtractedDoc(file.name, "", emptyList())
            }

            val fib = parseFib(docBytes)
            if (fib.isEncrypted) {
                return ExtractedDoc(
                    title = file.name,
                    text = "",
                    paragraphs = emptyList(),
                    isEncrypted = true
                )
            }

            val tableStreamName = if (fib.useTable1) "1Table" else "0Table"
            val tableBytes = cfb.openStream(tableStreamName)
                ?: cfb.openStream(if (fib.useTable1) "0Table" else "1Table")

            return extractFromStreams(docBytes, tableBytes, file.name)
        }
    }

    fun extractFromWordDocumentStream(
        bytes: ByteArray,
        fileName: String,
        tableBytes: ByteArray? = null
    ): ExtractedDoc = extractFromStreams(bytes, tableBytes, fileName)

    fun extractFromStreams(
        wordDocBytes: ByteArray,
        tableBytes: ByteArray?,
        fileName: String
    ): ExtractedDoc {
        if (wordDocBytes.size < 64) return ExtractedDoc(fileName, "", emptyList())
        val fib = parseFib(wordDocBytes)
        if (fib.isEncrypted) {
            return ExtractedDoc(fileName, "", emptyList(), isEncrypted = true)
        }

        val pieceText = if (tableBytes != null && fib.fcClx >= 0 && fib.lcbClx > 0) {
            extractTextFromPieceTable(wordDocBytes, tableBytes, fib)
        } else null

        if (pieceText != null && pieceText.rawText.isNotBlank()) {
            return buildExtractedDoc(fileName, pieceText.rawText, pieceText.truncated)
        }

        // Heuristic fallback for synthetic streams or damaged piece tables.
        val heuristic = extractHeuristicParagraphs(wordDocBytes)
        val blocks = linesToStructuredBlocks(heuristic)
        val fullText = heuristic.joinToString("\n\n")
        return ExtractedDoc(
            title = fileName,
            text = fullText,
            paragraphs = heuristic,
            blocks = blocks
        )
    }

    private data class FibInfo(
        val wIdent: Int,
        val nFib: Int,
        val isEncrypted: Boolean,
        val useTable1: Boolean,
        val ccpText: Int,
        val fcClx: Int,
        val lcbClx: Int
    )

    private fun parseFib(bytes: ByteArray): FibInfo {
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val wIdent = bb.getShort(0).toInt() and 0xFFFF
        val nFib = bb.getShort(2).toInt() and 0xFFFF
        val flags = bb.getShort(10).toInt() and 0xFFFF
        val isEncrypted = (flags and 0x0100) != 0
        val useTable1 = (flags and 0x0200) != 0

        var ccpText = 0
        var fcClx = 0
        var lcbClx = 0

        if (bytes.size >= 156) {
            val csw = bb.getShort(32).toInt() and 0xFFFF
            val fibRgLwCountOffset = 34 + csw * 2
            if (fibRgLwCountOffset in 34 until (bytes.size - 4)) {
                val cslw = bb.getShort(fibRgLwCountOffset).toInt() and 0xFFFF
                val fibRgLwStart = fibRgLwCountOffset + 2
                if (cslw >= 4 && fibRgLwStart + 16 <= bytes.size) {
                    ccpText = bb.getInt(fibRgLwStart + 12)
                }
                val fibRgFcLcbCountOffset = fibRgLwStart + cslw * 4
                if (fibRgFcLcbCountOffset in 64 until (bytes.size - 2)) {
                    val cbRgFcLcb = bb.getShort(fibRgFcLcbCountOffset).toInt() and 0xFFFF
                    val fcLcbStart = fibRgFcLcbCountOffset + 2
                    // Clx is pair index 33 in FibRgFcLcb97 (offset 154 + 33*8 = 418 for standard Word97+).
                    val clxOffset = fcLcbStart + 33 * 8
                    if (cbRgFcLcb > 33 && clxOffset + 8 <= bytes.size) {
                        fcClx = bb.getInt(clxOffset)
                        lcbClx = bb.getInt(clxOffset + 4)
                    }
                }
            }
        }
        return FibInfo(
            wIdent = wIdent,
            nFib = nFib,
            isEncrypted = isEncrypted,
            useTable1 = useTable1,
            ccpText = ccpText,
            fcClx = fcClx,
            lcbClx = lcbClx
        )
    }

    private data class PieceTableText(val rawText: String, val truncated: Boolean)

    private fun extractTextFromPieceTable(
        wordDoc: ByteArray,
        table: ByteArray,
        fib: FibInfo
    ): PieceTableText? {
        val clxStart = fib.fcClx
        val clxLen = fib.lcbClx
        if (clxStart < 0 || clxLen <= 0 || clxStart + clxLen > table.size) return null

        var pos = clxStart
        val clxEnd = clxStart + clxLen
        val tb = ByteBuffer.wrap(table).order(ByteOrder.LITTLE_ENDIAN)

        // Skip zero or more Prc (0x01) records before Pcdt (0x02).
        var prcGuards = 0
        while (pos < clxEnd && table[pos].toInt() == 0x01 && prcGuards++ < 256) {
            if (pos + 3 > clxEnd) return null
            val cbGrpprl = tb.getShort(pos + 1).toInt() and 0xFFFF
            pos += 3 + cbGrpprl
        }

        if (pos + 5 > clxEnd || table[pos].toInt() != 0x02) return null
        val plcPcdSize = tb.getInt(pos + 1)
        val plcPcdStart = pos + 5
        if (plcPcdSize < 16 || plcPcdStart + plcPcdSize > table.size) return null

        val pieceCount = (plcPcdSize - 4) / 12
        if (pieceCount <= 0 || pieceCount > 200_000) return null

        val pcdBase = plcPcdStart + 4 * (pieceCount + 1)
        if (pcdBase + pieceCount * 8 > table.size) return null

        val mainTextCharLimit = if (fib.ccpText in 1..MAX_EXTRACTED_CHARS) fib.ccpText else MAX_EXTRACTED_CHARS
        val out = StringBuilder(minOf(mainTextCharLimit, 256 * 1024))
        var truncated = false
        var consumedChars = 0

        for (idx in 0 until pieceCount) {
            if (consumedChars >= mainTextCharLimit || out.length >= MAX_EXTRACTED_CHARS) {
                truncated = true
                break
            }
            val cpStart = tb.getInt(plcPcdStart + idx * 4)
            val cpEnd = tb.getInt(plcPcdStart + (idx + 1) * 4)
            if (cpStart < 0 || cpEnd <= cpStart) continue
            val charLen = cpEnd - cpStart

            val fcRaw = tb.getInt(pcdBase + idx * 8 + 2)
            val isCompressed = (fcRaw and 0x40000000) != 0
            val fcValue = fcRaw and 0x3FFFFFFF
            val allowedChars = minOf(charLen, mainTextCharLimit - consumedChars, MAX_EXTRACTED_CHARS - out.length)
            if (allowedChars <= 0) break

            if (isCompressed) {
                val byteStart = fcValue ushr 1
                if (byteStart >= 0 && byteStart < wordDoc.size) {
                    val byteLen = minOf(allowedChars, wordDoc.size - byteStart)
                    out.append(String(wordDoc, byteStart, byteLen, CP1252))
                }
            } else {
                val byteStart = fcValue
                if (byteStart >= 0 && byteStart + 1 < wordDoc.size) {
                    val maxEvenBytes = ((wordDoc.size - byteStart) / 2) * 2
                    val byteLen = minOf(allowedChars * 2, maxEvenBytes)
                    if (byteLen > 0) {
                        out.append(String(wordDoc, byteStart, byteLen, Charsets.UTF_16LE))
                    }
                }
            }
            consumedChars += allowedChars
            if (allowedChars < charLen) {
                truncated = true
                break
            }
        }

        return PieceTableText(out.toString(), truncated)
    }

    private fun buildExtractedDoc(
        fileName: String,
        rawText: String,
        initialTruncated: Boolean
    ): ExtractedDoc {
        val cleaned = stripWordFieldCodesAndControls(rawText)
        val rawSegments = cleaned.split('\r')
        val blocks = ArrayList<DocBlock>()
        val paragraphs = ArrayList<String>()
        var pendingTableRows = ArrayList<List<String>>()
        var pendingCurrentRow = ArrayList<String>()
        var truncated = initialTruncated

        fun flushTableIfAny() {
            if (pendingCurrentRow.isNotEmpty()) {
                pendingTableRows.add(pendingCurrentRow.toList())
                pendingCurrentRow.clear()
            }
            if (pendingTableRows.isNotEmpty()) {
                val maxCols = pendingTableRows.maxOfOrNull { it.size } ?: 0
                if (maxCols > 0) {
                    val normalizedRows = pendingTableRows.map { row ->
                        if (row.size == maxCols) row else row + List(maxCols - row.size) { "" }
                    }
                    blocks.add(DocBlock.Table(normalizedRows))
                }
                pendingTableRows.clear()
            }
        }

        for (seg in rawSegments) {
            if (blocks.size >= MAX_EXTRACTED_BLOCKS) {
                truncated = true
                break
            }
            val cellCount = seg.count { it == '\u0007' }
            if (cellCount >= 1) {
                val parts = seg.split('\u0007')
                if (cellCount >= 2 && parts.dropLast(1).all { it.isBlank() } && pendingCurrentRow.isNotEmpty()) {
                    // End-of-row marker `\u0007\u0007` or empty trailing cell row mark.
                    pendingTableRows.add(pendingCurrentRow.toList())
                    pendingCurrentRow.clear()
                } else {
                    val cells = if (parts.last().isBlank()) parts.dropLast(1) else parts
                    for (rawCell in cells) {
                        val cellText = rawCell.replace('\u000B', '\n').trim()
                        if (cellText.isEmpty() && pendingCurrentRow.isNotEmpty()) {
                            // Empty cell terminator (`\u0007` at row end) closes the current row.
                            pendingTableRows.add(pendingCurrentRow.toList())
                            pendingCurrentRow.clear()
                        } else if (cellText.isNotEmpty() || cells.size == 1) {
                            pendingCurrentRow.add(cellText)
                            if (cellText.isNotEmpty()) paragraphs.add(cellText)
                        }
                    }
                    // If a single `\r`-terminated segment held multiple cells and wasn't explicitly closed,
                    // finalize it as a row when no trailing blank marker was present and another row follows.
                    if (cells.size >= 2 && pendingCurrentRow.isNotEmpty()) {
                        pendingTableRows.add(pendingCurrentRow.toList())
                        pendingCurrentRow.clear()
                    }
                }
            } else {
                flushTableIfAny()
                val text = seg.replace('\u000B', '\n').replace('\u000C', '\n').trim()
                if (text.isNotEmpty()) {
                    paragraphs.add(text)
                    blocks.add(classifyBlock(text, isFirst = blocks.isEmpty()))
                }
            }
        }
        flushTableIfAny()

        return ExtractedDoc(
            title = fileName,
            text = paragraphs.joinToString("\n\n"),
            paragraphs = paragraphs,
            blocks = blocks,
            isEncrypted = false,
            truncated = truncated
        )
    }

    /**
     * Removes Word binary field instruction sections (`\u0013` ... `\u0014`) while keeping visible
     * field display text (`\u0014` ... `\u0015`) and normal text, plus skips OLE inline object anchors.
     */
    private fun stripWordFieldCodesAndControls(raw: String): String {
        val sb = StringBuilder(raw.length)
        var fieldDepth = 0
        var inInstruction = false
        for (ch in raw) {
            when (ch) {
                '\u0013' -> {
                    fieldDepth++
                    inInstruction = true
                }
                '\u0014' -> {
                    if (fieldDepth > 0) inInstruction = false
                }
                '\u0015' -> {
                    if (fieldDepth > 0) fieldDepth--
                    if (fieldDepth == 0) inInstruction = false
                }
                else -> {
                    if (inInstruction) continue
                    when {
                        ch == '\r' || ch == '\n' -> sb.append('\r')
                        ch == '\u0007' || ch == '\u000B' || ch == '\u000C' || ch == '\t' -> sb.append(ch)
                        ch.code < 0x20 -> {
                            // Skip Word special anchors (\u0001..etc.) cleanly.
                        }
                        else -> sb.append(ch)
                    }
                }
            }
        }
        return sb.toString()
    }

    private fun extractHeuristicParagraphs(bytes: ByteArray): List<String> {
        if (bytes.size <= 512) return emptyList()
        val paragraphs = mutableListOf<String>()
        val currentParagraph = StringBuilder()
        var totalChars = 0
        var i = 512
        while (i < bytes.size - 1 && paragraphs.size < MAX_EXTRACTED_BLOCKS && totalChars < MAX_EXTRACTED_CHARS) {
            val b0 = bytes[i].toInt() and 0xFF
            val b1 = bytes[i + 1].toInt() and 0xFF
            if (b1 == 0 && (b0 in 0x20..0x7E || b0 in 0xA0..0xFF || b0 == 0x09 || b0 == 0x0A || b0 == 0x0D)) {
                val ch = b0.toChar()
                if (ch == '\r' || ch == '\n' || b0 == 0x07) {
                    if (currentParagraph.isNotBlank()) {
                        val trimmed = currentParagraph.toString().trim()
                        paragraphs.add(trimmed)
                        totalChars += trimmed.length
                        currentParagraph.clear()
                    }
                } else if (ch == '\t') {
                    currentParagraph.append("    ")
                } else {
                    currentParagraph.append(ch)
                }
                i += 2
            } else if (b0 == 0x0D || b0 == 0x0A || b0 == 0x07) {
                if (currentParagraph.isNotBlank()) {
                    val trimmed = currentParagraph.toString().trim()
                    paragraphs.add(trimmed)
                    totalChars += trimmed.length
                    currentParagraph.clear()
                }
                i += 1
            } else if (b0 in 0x20..0x7E && (b1 in 0x20..0x7E || b1 == 0x0D || b1 == 0x0A || b1 == 0x07)) {
                currentParagraph.append(b0.toChar())
                i += 1
            } else {
                if (currentParagraph.length > 80 && currentParagraph.isNotBlank()) {
                    val trimmed = currentParagraph.toString().trim()
                    paragraphs.add(trimmed)
                    totalChars += trimmed.length
                    currentParagraph.clear()
                }
                i += 2
            }
        }
        if (currentParagraph.isNotBlank() && paragraphs.size < MAX_EXTRACTED_BLOCKS && totalChars < MAX_EXTRACTED_CHARS) {
            paragraphs.add(currentParagraph.toString().trim())
        }
        return paragraphs.filter { p ->
            val printableRatio = p.count {
                it.isLetterOrDigit() || it.isWhitespace() || it in ".,;:!?'\"()-+/*[]{}@#$%&"
            }.toDouble() / p.length
            p.length >= 3 && printableRatio >= 0.85
        }
    }

    private fun linesToStructuredBlocks(lines: List<String>): List<DocBlock> =
        lines.mapIndexed { idx, line -> classifyBlock(line, isFirst = idx == 0) }

    private fun classifyBlock(text: String, isFirst: Boolean): DocBlock {
        val trimmed = text.trim()
        return when {
            trimmed.startsWith("• ") || trimmed.startsWith("- ") || trimmed.startsWith("* ") ->
                DocBlock.BulletItem(trimmed.substring(2).trim())
            trimmed.length in 3..80 && !trimmed.contains('\n') && !trimmed.endsWith(".") && !trimmed.endsWith(",") && !trimmed.endsWith(";") -> {
                val words = trimmed.split(Regex("\\s+")).size
                when {
                    isFirst && words <= 10 -> DocBlock.Heading(1, trimmed)
                    words <= 8 -> DocBlock.Heading(2, trimmed)
                    else -> DocBlock.Paragraph(trimmed)
                }
            }
            else -> DocBlock.Paragraph(trimmed)
        }
    }

    private fun looksLikeRtf(file: File): Boolean = runCatching {
        val head = ByteArray(16)
        val n = file.inputStream().use { it.read(head) }.coerceAtLeast(0)
        n >= 5 && String(head, 0, n, Charsets.ISO_8859_1).trimStart().startsWith("{\\rtf")
    }.getOrDefault(false)
}
