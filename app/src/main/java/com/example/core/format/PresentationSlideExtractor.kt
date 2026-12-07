package com.example.core.format

import org.xml.sax.Attributes
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset
import java.util.zip.ZipFile
import javax.xml.parsers.SAXParserFactory

/**
 * Pure Kotlin bounded presentation parser supporting:
 * - OOXML presentations (.pptx, .pptm, .ppsx, .potx, .potm) via zip XML pull parsing
 * - OpenDocument presentations (.odp, .otp) via bounded XML pull parsing
 * - Legacy PowerPoint binary (.ppt) via [Ole2CompoundFile] "PowerPoint Document" record walking
 *
 * Uses strict entry, slide, and byte budgets so huge files open fast without OOM on low-RAM phones.
 */
object PresentationSlideExtractor {

    data class ExtractedSlide(
        val slideNumber: Int,
        val title: String,
        val bodyParagraphs: List<String>,
        val speakerNotes: String = ""
    )

    data class PresentationDeck(
        val slides: List<ExtractedSlide>,
        val formatLabel: String,
        val truncated: Boolean = false,
        val note: String? = null
    )

    private val SLIDE_XML_REGEX = Regex("""^ppt/slides/slide(\d+)\.xml$""", RegexOption.IGNORE_CASE)
    private val NOTES_XML_REGEX = Regex("""^ppt/notesSlides/notesSlide(\d+)\.xml$""", RegexOption.IGNORE_CASE)

    fun extract(
        file: File,
        maxSlides: Int = PptxPreviewPolicy.HARD_SLIDE_LIMIT,
        maxTotalBytes: Int = 20 * 1024 * 1024
    ): PresentationDeck {
        if (!file.exists() || !file.isFile) {
            return PresentationDeck(emptyList(), "Presentation", note = "File not found.")
        }
        val ext = file.extension.lowercase()
        return when {
            ext in PptxPreviewPolicy.OOXML_PRESENTATION_EXTENSIONS -> extractOoxml(file, maxSlides, maxTotalBytes)
            ext in PptxPreviewPolicy.ODF_PRESENTATION_EXTENSIONS -> extractOdp(file, maxSlides, maxTotalBytes)
            ext in PptxPreviewPolicy.LEGACY_PRESENTATION_EXTENSIONS -> extractLegacyPpt(file, maxSlides)
            else -> PresentationDeck(emptyList(), ext.uppercase().ifEmpty { "Presentation" }, note = "Unsupported presentation format.")
        }
    }

    private fun extractOoxml(file: File, maxSlides: Int, maxTotalBytes: Int): PresentationDeck {
        return runCatching {
            ZipFile(file).use { zip ->
                val slideEntries = mutableListOf<Pair<Int, java.util.zip.ZipEntry>>()
                val notesMap = HashMap<Int, java.util.zip.ZipEntry>()
                val entries = zip.entries()
                var scannedEntries = 0
                while (entries.hasMoreElements() && scannedEntries++ < 4096) {
                    val entry = entries.nextElement()
                    if (entry.isDirectory) continue
                    val norm = entry.name.replace('\\', '/')
                    SLIDE_XML_REGEX.matchEntire(norm)?.let { m ->
                        val num = m.groupValues[1].toIntOrNull() ?: return@let
                        slideEntries.add(num to entry)
                    }
                    NOTES_XML_REGEX.matchEntire(norm)?.let { m ->
                        val num = m.groupValues[1].toIntOrNull() ?: return@let
                        notesMap[num] = entry
                    }
                }
                slideEntries.sortBy { it.first }
                val truncated = slideEntries.size > maxSlides
                val limited = slideEntries.take(maxSlides)
                val outSlides = ArrayList<ExtractedSlide>(limited.size)
                var remainingBytes = maxTotalBytes

                for ((index, pair) in limited.withIndex()) {
                    val (slideNum, entry) = pair
                    if (remainingBytes <= 0) {
                        return PresentationDeck(
                            slides = outSlides,
                            formatLabel = file.extension.uppercase(),
                            truncated = true,
                            note = "Stopped early to protect device memory after ${outSlides.size} slides."
                        )
                    }
                    val paragraphs = zip.getInputStream(entry).use { stream ->
                        parseDrawingMlParagraphs(BoundedInputStream(stream, minOf(remainingBytes, 2 * 1024 * 1024)))
                    }
                    remainingBytes -= (entry.size.coerceIn(0L, 2_000_000L)).toInt()
                    val notes = notesMap[slideNum]?.let { nEntry ->
                        if (remainingBytes > 8_192) {
                            zip.getInputStream(nEntry).use { nStream ->
                                parseDrawingMlParagraphs(BoundedInputStream(nStream, 512 * 1024))
                                    .filter { !it.matches(Regex("^\\d+$")) }
                                    .joinToString("\n")
                            }
                        } else ""
                    }.orEmpty()

                    val title = paragraphs.firstOrNull()?.take(120) ?: "Slide ${index + 1}"
                    val body = if (paragraphs.size > 1) paragraphs.drop(1) else emptyList()
                    outSlides.add(
                        ExtractedSlide(
                            slideNumber = index + 1,
                            title = title,
                            bodyParagraphs = body,
                            speakerNotes = notes
                        )
                    )
                }

                PresentationDeck(
                    slides = outSlides,
                    formatLabel = file.extension.uppercase(),
                    truncated = truncated,
                    note = if (truncated) "Showing the first $maxSlides of ${slideEntries.size} slides to protect device memory." else null
                )
            }
        }.getOrElse { err ->
            PresentationDeck(
                slides = emptyList(),
                formatLabel = file.extension.uppercase(),
                note = err.message ?: "Could not parse presentation archive."
            )
        }
    }

    private fun createSafeSaxParser(): javax.xml.parsers.SAXParser {
        val factory = SAXParserFactory.newInstance().apply {
            isNamespaceAware = false
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        }
        return factory.newSAXParser()
    }

    private fun parseDrawingMlParagraphs(input: InputStream): List<String> {
        val paragraphs = mutableListOf<String>()
        val currentParagraph = StringBuilder()
        var inTextRun = false

        val handler = object : DefaultHandler() {
            override fun startElement(uri: String?, localName: String?, qName: String, attributes: Attributes?) {
                val name = qName.substringAfterLast(':')
                when (name) {
                    "p" -> currentParagraph.clear()
                    "t" -> inTextRun = true
                    "br" -> if (currentParagraph.isNotEmpty()) currentParagraph.append('\n')
                }
            }

            override fun characters(ch: CharArray, start: Int, length: Int) {
                if (inTextRun && length > 0) {
                    currentParagraph.append(ch, start, length)
                }
            }

            override fun endElement(uri: String?, localName: String?, qName: String) {
                val name = qName.substringAfterLast(':')
                when (name) {
                    "t" -> inTextRun = false
                    "p" -> {
                        val clean = currentParagraph.toString().trim()
                        if (clean.isNotEmpty()) {
                            paragraphs.add(clean)
                        }
                        currentParagraph.clear()
                    }
                }
            }
        }
        createSafeSaxParser().parse(input, handler)
        return paragraphs
    }

    private class StopParsingSignal : SAXException("Slide limit reached")

    private fun extractOdp(file: File, maxSlides: Int, maxTotalBytes: Int): PresentationDeck {
        return runCatching {
            ZipFile(file).use { zip ->
                val contentEntry = zip.getEntry("content.xml")
                    ?: return PresentationDeck(emptyList(), "ODP", note = "Missing content.xml in presentation.")
                zip.getInputStream(contentEntry).use { raw ->
                    val bounded = BoundedInputStream(raw, minOf(maxTotalBytes, 12 * 1024 * 1024))
                    val slides = mutableListOf<ExtractedSlide>()
                    var inPage = false
                    var inNotes = false
                    var inTextElement = false
                    var currentPageName = ""
                    val pageParagraphs = mutableListOf<String>()
                    val notesParagraphs = mutableListOf<String>()
                    val currentPara = StringBuilder()
                    var truncated = false

                    val handler = object : DefaultHandler() {
                        override fun startElement(uri: String?, localName: String?, qName: String, attributes: Attributes?) {
                            val local = qName.substringAfterLast(':')
                            when {
                                qName == "draw:page" || local == "page" -> {
                                    if (slides.size >= maxSlides) {
                                        truncated = true
                                        throw StopParsingSignal()
                                    }
                                    inPage = true
                                    inNotes = false
                                    currentPageName = attributes?.getValue("draw:name").orEmpty()
                                    pageParagraphs.clear()
                                    notesParagraphs.clear()
                                }
                                (qName == "presentation:notes" || local == "notes") && inPage -> {
                                    inNotes = true
                                }
                                (local == "p" || local == "h") && inPage -> {
                                    inTextElement = true
                                    currentPara.clear()
                                }
                                local == "line-break" && inTextElement -> currentPara.append('\n')
                                local == "s" && inTextElement -> currentPara.append(' ')
                                local == "tab" && inTextElement -> currentPara.append("  ")
                            }
                        }

                        override fun characters(ch: CharArray, start: Int, length: Int) {
                            if (inTextElement && inPage && length > 0) {
                                currentPara.append(ch, start, length)
                            }
                        }

                        override fun endElement(uri: String?, localName: String?, qName: String) {
                            val local = qName.substringAfterLast(':')
                            when {
                                (local == "p" || local == "h") && inPage -> {
                                    inTextElement = false
                                    val clean = currentPara.toString().trim()
                                    if (clean.isNotEmpty()) {
                                        if (inNotes) notesParagraphs.add(clean)
                                        else pageParagraphs.add(clean)
                                    }
                                    currentPara.clear()
                                }
                                (qName == "presentation:notes" || local == "notes") && inPage -> {
                                    inNotes = false
                                }
                                qName == "draw:page" || local == "page" -> {
                                    if (inPage) {
                                        val num = slides.size + 1
                                        val title = pageParagraphs.firstOrNull()?.take(120)
                                            ?: currentPageName.ifBlank { "Slide $num" }
                                        val body = if (pageParagraphs.size > 1) pageParagraphs.drop(1) else emptyList()
                                        slides.add(
                                            ExtractedSlide(
                                                slideNumber = num,
                                                title = title,
                                                bodyParagraphs = body,
                                                speakerNotes = notesParagraphs.joinToString("\n")
                                            )
                                        )
                                    }
                                    inPage = false
                                    inNotes = false
                                }
                            }
                        }
                    }

                    try {
                        createSafeSaxParser().parse(bounded, handler)
                    } catch (_: StopParsingSignal) {
                        // Bounded slide limit reached cleanly.
                    }

                    PresentationDeck(
                        slides = slides,
                        formatLabel = file.extension.uppercase(),
                        truncated = truncated || slides.size >= maxSlides
                    )
                }
            }
        }.getOrElse { err ->
            PresentationDeck(emptyList(), "ODP", note = err.message ?: "Could not parse ODP presentation.")
        }
    }

    private fun extractLegacyPpt(file: File, maxSlides: Int): PresentationDeck {
        if (!Ole2CompoundFile.isOle2File(file)) {
            return PresentationDeck(
                slides = emptyList(),
                formatLabel = "PPT",
                note = "File is not a valid legacy PowerPoint OLE2 document."
            )
        }
        return runCatching {
            Ole2CompoundFile.open(file).use { cfb ->
                val streamBytes = cfb.openStream("PowerPoint Document", PptxPreviewPolicy.MAX_PPT_STREAM_BYTES)
                    ?: return PresentationDeck(
                        slides = emptyList(),
                        formatLabel = "PPT",
                        note = "PowerPoint Document stream missing in this .ppt file."
                    )
                parsePowerPointDocumentStream(streamBytes, maxSlides)
            }
        }.getOrElse { err ->
            PresentationDeck(
                slides = emptyList(),
                formatLabel = "PPT",
                note = err.message ?: "Unable to read legacy PowerPoint binary stream."
            )
        }
    }

    /**
     * Walks MS-PPT binary record headers inside "PowerPoint Document":
     * - Container records have `recVer == 0xF`
     * - Groups text atoms (`RT_TextCharsAtom` 4000, `RT_TextBytesAtom` 4008) by slide boundary
     *   (`RT_Slide` 1006, `RT_SlidePersistAtom` 1011) while skipping `RT_MainMaster` / `RT_HeadersFooters`.
     */
    internal fun parsePowerPointDocumentStream(stream: ByteArray, maxSlides: Int = PptxPreviewPolicy.HARD_SLIDE_LIMIT): PresentationDeck {
        if (stream.size < 8) {
            return PresentationDeck(emptyList(), "PPT", note = "PowerPoint stream is empty.")
        }
        val bb = ByteBuffer.wrap(stream).order(ByteOrder.LITTLE_ENDIAN)
        val slideBuckets = mutableListOf<MutableList<String>>()
        val noteBuckets = HashMap<Int, MutableList<String>>()
        var currentSlideIdx = -1
        var truncated = false
        val cp1252 = Charset.forName("windows-1252")

        fun ensureSlide(): MutableList<String>? {
            if (currentSlideIdx < 0) {
                if (slideBuckets.size >= maxSlides) {
                    truncated = true
                    return null
                }
                slideBuckets.add(mutableListOf())
                currentSlideIdx = slideBuckets.lastIndex
            }
            return slideBuckets[currentSlideIdx]
        }

        fun walk(start: Int, end: Int, inMaster: Boolean, inNotes: Boolean, inEnvironment: Boolean, depth: Int) {
            if (depth > 24 || truncated) return
            var pos = start
            while (pos + 8 <= end && !truncated) {
                val verInst = bb.getShort(pos).toInt() and 0xFFFF
                val recVer = verInst and 0x0F
                val recType = bb.getShort(pos + 2).toInt() and 0xFFFF
                val rawLen = bb.getInt(pos + 4).toLong() and 0xFFFFFFFFL
                val payloadStart = pos + 8
                val clampedEnd = minOf(end.toLong(), payloadStart.toLong() + rawLen).toInt()
                if (clampedEnd < payloadStart) break

                val isContainer = recVer == 0xF
                if (isContainer) {
                    val nextMaster = inMaster || recType == RT_MAIN_MASTER
                    val nextNotes = inNotes || recType == RT_NOTES
                    val nextEnv = inEnvironment || recType == RT_ENVIRONMENT
                    if (recType == RT_SLIDE && !nextMaster) {
                        if (slideBuckets.size >= maxSlides) {
                            truncated = true
                            break
                        }
                        slideBuckets.add(mutableListOf())
                        currentSlideIdx = slideBuckets.lastIndex
                    }
                    walk(payloadStart, clampedEnd, nextMaster, nextNotes, nextEnv, depth + 1)
                } else if (!inMaster && !inEnvironment) {
                    when (recType) {
                        RT_SLIDE_PERSIST_ATOM -> {
                            // Marks sequential slide entry in SlideListWithText if not already in RT_Slide
                            if (slideBuckets.size < maxSlides) {
                                slideBuckets.add(mutableListOf())
                                currentSlideIdx = slideBuckets.lastIndex
                            } else {
                                truncated = true
                            }
                        }
                        RT_TEXT_CHARS_ATOM -> {
                            val len = clampedEnd - payloadStart
                            if (len in 2..1_000_000) {
                                val text = String(stream, payloadStart, len, Charsets.UTF_16LE)
                                    .replace('\r', '\n')
                                    .replace('\u000B', '\n')
                                    .trim()
                                if (text.isNotEmpty()) {
                                    if (inNotes && currentSlideIdx >= 0) {
                                        noteBuckets.getOrPut(currentSlideIdx) { mutableListOf() }.add(text)
                                    } else {
                                        ensureSlide()?.add(text)
                                    }
                                }
                            }
                        }
                        RT_TEXT_BYTES_ATOM -> {
                            val len = clampedEnd - payloadStart
                            if (len in 1..1_000_000) {
                                val text = String(stream, payloadStart, len, cp1252)
                                    .replace('\r', '\n')
                                    .replace('\u000B', '\n')
                                    .trim()
                                if (text.isNotEmpty()) {
                                    if (inNotes && currentSlideIdx >= 0) {
                                        noteBuckets.getOrPut(currentSlideIdx) { mutableListOf() }.add(text)
                                    } else {
                                        ensureSlide()?.add(text)
                                    }
                                }
                            }
                        }
                    }
                }
                pos = clampedEnd
            }
        }

        walk(0, stream.size, inMaster = false, inNotes = false, inEnvironment = false, depth = 0)

        val nonEmptySlides = slideBuckets.mapIndexedNotNull { origIdx, runs ->
            if (runs.isEmpty()) null else origIdx to runs
        }
        val builtSlides = nonEmptySlides.mapIndexed { idx, (origIdx, runs) ->
            val lines = runs.flatMap { it.split('\n') }.map { it.trim() }.filter { it.isNotEmpty() }
            val title = lines.firstOrNull()?.take(120) ?: "Slide ${idx + 1}"
            val body = if (lines.size > 1) lines.drop(1) else emptyList()
            val notes = noteBuckets[origIdx]?.joinToString("\n").orEmpty()
            ExtractedSlide(
                slideNumber = idx + 1,
                title = title,
                bodyParagraphs = body,
                speakerNotes = notes
            )
        }

        return PresentationDeck(
            slides = builtSlides,
            formatLabel = "PPT",
            truncated = truncated,
            note = if (builtSlides.isEmpty()) "No readable text slides found in this .ppt file." else null
        )
    }

    private class BoundedInputStream(
        private val delegate: InputStream,
        private val maxBytes: Int
    ) : InputStream() {
        private var remaining = maxBytes
        override fun read(): Int {
            if (remaining <= 0) return -1
            val b = delegate.read()
            if (b >= 0) remaining--
            return b
        }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (remaining <= 0) return -1
            val n = delegate.read(b, off, minOf(len, remaining))
            if (n > 0) remaining -= n
            return n
        }
    }

    private const val RT_SLIDE = 1006
    private const val RT_NOTES = 1008
    private const val RT_ENVIRONMENT = 1009
    private const val RT_SLIDE_PERSIST_ATOM = 1011
    private const val RT_MAIN_MASTER = 1016
    private const val RT_TEXT_CHARS_ATOM = 4000
    private const val RT_TEXT_BYTES_ATOM = 4008
}
