package com.example.core.format

import org.xml.sax.Attributes
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import javax.xml.parsers.SAXParserFactory

/**
 * Pure Kotlin bounded presentation parser supporting:
 * - OOXML presentations (.pptx, .pptm, .ppsx, .potx, .potm):
 *   - slide dimensions (`<p:sldSz>`) & canonical slide ordering
 *   - slide background fills & background images (`<p:bg>`)
 *   - `slideN.xml.rels` relationship resolution (`r:embed` -> `ppt/media/...`)
 *   - `<p:pic>` EMU geometry + `<a:srcRect>` crop
 *   - `<p:sp>` positioned text boxes (`<a:xfrm>`, font size/bold/fill hints)
 * - OpenDocument presentations (.odp, .otp) via bounded XML pull parsing
 * - Legacy PowerPoint binary (.ppt) via [Ole2CompoundFile] "PowerPoint Document" record walking
 *
 * Uses strict entry, slide, and byte budgets so huge files open fast without OOM on low-RAM phones.
 */
object PresentationSlideExtractor {

    data class NormalizedRect(
        val left: Float,
        val top: Float,
        val width: Float,
        val height: Float
    )

    data class ImageCropRect(
        val left: Float = 0f,
        val top: Float = 0f,
        val right: Float = 0f,
        val bottom: Float = 0f
    )

    enum class SlideTextAlign {
        START,
        CENTER,
        END,
        JUSTIFY
    }

    data class SlideImageElement(
        val mediaEntryPath: String,
        val bounds: NormalizedRect,
        val crop: ImageCropRect = ImageCropRect(),
        val description: String = ""
    )

    data class SlideTextBox(
        val bounds: NormalizedRect,
        val paragraphs: List<String>,
        val isTitle: Boolean = false,
        val fontSizeSpHint: Float? = null,
        val isBoldHint: Boolean = false,
        val isItalicHint: Boolean = false,
        val fillHex: String? = null,
        val textColorHex: String? = null,
        val alignCenter: Boolean = false,
        val textAlign: SlideTextAlign = if (alignCenter) SlideTextAlign.CENTER else SlideTextAlign.START
    )

    data class TableCellSpan(
        val rowSpan: Int = 1,
        val colSpan: Int = 1,
        val isMergedContinuation: Boolean = false
    )

    data class SlideTable(
        val bounds: NormalizedRect,
        val rows: List<List<String>>,
        val columnWidthFractions: List<Float> = emptyList(),
        val cellSpans: List<List<TableCellSpan>> = emptyList()
    )

    data class SlideChartPlaceholder(
        val bounds: NormalizedRect,
        val title: String = "Chart",
        val chartTypeHint: String = "Chart"
    )

    data class ExtractedSlide(
        val slideNumber: Int,
        val title: String,
        val bodyParagraphs: List<String>,
        val speakerNotes: String = "",
        val slideWidthEmu: Long = PptxPreviewPolicy.DEFAULT_SLIDE_WIDTH_EMU,
        val slideHeightEmu: Long = PptxPreviewPolicy.DEFAULT_SLIDE_HEIGHT_EMU,
        val backgroundHex: String? = null,
        val backgroundImageEntry: String? = null,
        val imageElements: List<SlideImageElement> = emptyList(),
        val textBoxes: List<SlideTextBox> = emptyList(),
        val tables: List<SlideTable> = emptyList(),
        val charts: List<SlideChartPlaceholder> = emptyList()
    )

    data class PresentationDeck(
        val slides: List<ExtractedSlide>,
        val formatLabel: String,
        val truncated: Boolean = false,
        val note: String? = null,
        val sourceFilePath: String? = null,
        val slideWidthEmu: Long = PptxPreviewPolicy.DEFAULT_SLIDE_WIDTH_EMU,
        val slideHeightEmu: Long = PptxPreviewPolicy.DEFAULT_SLIDE_HEIGHT_EMU,
        val totalSlideCountInArchive: Int = slides.size,
        val isTextOnlyFormat: Boolean = false
    )

    private val SLIDE_XML_REGEX = Regex("""^ppt/slides/slide(\d+)\.xml$""", RegexOption.IGNORE_CASE)
    private val NOTES_XML_REGEX = Regex("""^ppt/notesSlides/notesSlide(\d+)\.xml$""", RegexOption.IGNORE_CASE)
    private val HEX_COLOR_REGEX = Regex("""^[0-9a-fA-F]{6}$""")

    /** Fast zip entry scan to estimate slide count for shimmer skeleton rendering. */
    fun peekSlideCount(file: File): Int? {
        if (!file.exists() || !file.isFile) return null
        val ext = file.extension.lowercase()
        if (ext !in PptxPreviewPolicy.OOXML_PRESENTATION_EXTENSIONS) return null
        return runCatching {
            ZipFile(file).use { zip ->
                var count = 0
                var scanned = 0
                val entries = zip.entries()
                while (entries.hasMoreElements() && scanned++ < 4096) {
                    val entry = entries.nextElement()
                    if (!entry.isDirectory && SLIDE_XML_REGEX.matches(entry.name.replace('\\', '/'))) {
                        count++
                    }
                }
                count.takeIf { it > 0 }
            }
        }.getOrNull()
    }

    /** Reads bounded raw bytes of a media entry inside an OOXML `.pptx` zip archive. */
    fun readBoundedMediaEntry(
        file: File,
        entryPath: String,
        maxBytes: Int = PptxPreviewPolicy.MAX_MEDIA_ENTRY_BYTES
    ): ByteArray? {
        if (!file.exists() || !file.isFile || entryPath.isBlank()) return null
        return runCatching {
            ZipFile(file).use { zip ->
                val normalized = normalizeZipPath(entryPath)
                val entry = zip.getEntry(normalized)
                    ?: findZipEntryCaseInsensitive(zip, normalized)
                    ?: return null
                if (entry.isDirectory || entry.size > maxBytes.toLong()) return null
                zip.getInputStream(entry).use { raw ->
                    val bounded = BoundedInputStream(raw, maxBytes)
                    val out = ByteArrayOutputStream(entry.size.coerceIn(1024L, 262_144L).toInt())
                    val buf = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val n = bounded.read(buf)
                        if (n <= 0) break
                        total += n
                        if (total > maxBytes) return null
                        out.write(buf, 0, n)
                    }
                    out.toByteArray()
                }
            }
        }.getOrNull()
    }

    private fun findZipEntryCaseInsensitive(zip: ZipFile, normalizedPath: String): ZipEntry? {
        val entries = zip.entries()
        var scanned = 0
        while (entries.hasMoreElements() && scanned++ < 4096) {
            val e = entries.nextElement()
            if (!e.isDirectory && normalizeZipPath(e.name).equals(normalizedPath, ignoreCase = true)) {
                return e
            }
        }
        return null
    }

    fun extract(
        file: File,
        maxSlides: Int = PptxPreviewPolicy.HARD_SLIDE_LIMIT,
        maxTotalBytes: Int = 20 * 1024 * 1024
    ): PresentationDeck {
        if (!file.exists() || !file.isFile) {
            return PresentationDeck(
                slides = emptyList(),
                formatLabel = "Presentation",
                note = "File not found.",
                sourceFilePath = file.absolutePath
            )
        }
        val ext = file.extension.lowercase()
        return when {
            ext in PptxPreviewPolicy.OOXML_PRESENTATION_EXTENSIONS -> extractOoxml(file, maxSlides, maxTotalBytes)
            ext in PptxPreviewPolicy.ODF_PRESENTATION_EXTENSIONS -> extractOdp(file, maxSlides, maxTotalBytes)
            ext in PptxPreviewPolicy.LEGACY_PRESENTATION_EXTENSIONS -> extractLegacyPpt(file, maxSlides).copy(
                sourceFilePath = file.absolutePath,
                isTextOnlyFormat = true
            )
            else -> PresentationDeck(
                slides = emptyList(),
                formatLabel = ext.uppercase().ifEmpty { "Presentation" },
                note = "Unsupported presentation format.",
                sourceFilePath = file.absolutePath
            )
        }
    }

    internal fun normalizeZipPath(raw: String): String {
        val parts = raw.replace('\\', '/').trimStart('/').split('/')
        val out = ArrayDeque<String>()
        for (part in parts) {
            when {
                part.isEmpty() || part == "." -> Unit
                part == ".." -> if (out.isNotEmpty()) out.removeLast()
                else -> out.addLast(part)
            }
        }
        return out.joinToString("/")
    }

    internal fun resolveRelationshipTarget(baseXmlPath: String, rawTarget: String): String {
        val cleaned = rawTarget.replace('\\', '/').trim()
        if (cleaned.startsWith("/")) return normalizeZipPath(cleaned)
        val baseDir = baseXmlPath.replace('\\', '/').substringBeforeLast('/', "")
        val combined = if (baseDir.isEmpty()) cleaned else "$baseDir/$cleaned"
        return normalizeZipPath(combined)
    }

    private fun extractOoxml(file: File, maxSlides: Int, maxTotalBytes: Int): PresentationDeck {
        return runCatching {
            ZipFile(file).use { zip ->
                val entryMap = HashMap<String, ZipEntry>()
                val slideNumberedEntries = mutableListOf<Pair<Int, String>>()
                val notesMap = HashMap<Int, ZipEntry>()
                val entries = zip.entries()
                var scannedEntries = 0
                while (entries.hasMoreElements() && scannedEntries++ < 4096) {
                    val entry = entries.nextElement()
                    if (entry.isDirectory) continue
                    val norm = normalizeZipPath(entry.name)
                    entryMap[norm.lowercase()] = entry
                    SLIDE_XML_REGEX.matchEntire(norm)?.let { m ->
                        val num = m.groupValues[1].toIntOrNull() ?: return@let
                        slideNumberedEntries.add(num to norm)
                    }
                    NOTES_XML_REGEX.matchEntire(norm)?.let { m ->
                        val num = m.groupValues[1].toIntOrNull() ?: return@let
                        notesMap[num] = entry
                    }
                }
                slideNumberedEntries.sortBy { it.first }

                val presEntry = entryMap["ppt/presentation.xml"]
                val presRels = entryMap["ppt/_rels/presentation.xml.rels"]?.let { relEntry ->
                    zip.getInputStream(relEntry).use { parseRelationships(BoundedInputStream(it, 256 * 1024), "ppt/presentation.xml") }
                }.orEmpty()
                val presMeta = presEntry?.let { entry ->
                    zip.getInputStream(entry).use { parsePresentationXml(BoundedInputStream(it, 512 * 1024)) }
                }

                val themeColors = HashMap<String, String>().apply {
                    put("dk1", "#0F172A")
                    put("lt1", "#FFFFFF")
                    put("dk2", "#1E293B")
                    put("lt2", "#F8FAFC")
                    put("accent1", "#2563EB")
                    put("accent2", "#2E7D5B")
                    put("accent3", "#475569")
                    put("accent4", "#60A5FA")
                    put("accent5", "#4ADE80")
                    put("accent6", "#64748B")
                    val themePath = entryMap.keys.firstOrNull {
                        it.startsWith("ppt/theme/theme") && it.endsWith(".xml")
                    }
                    if (themePath != null) {
                        entryMap[themePath]?.let { tEntry ->
                            zip.getInputStream(tEntry).use { tStream ->
                                putAll(parseThemeColors(BoundedInputStream(tStream, 256 * 1024)))
                            }
                        }
                    }
                    this["tx1"] = this["dk1"] ?: "#0F172A"
                    this["bg1"] = this["lt1"] ?: "#FFFFFF"
                    this["tx2"] = this["dk2"] ?: "#1E293B"
                    this["bg2"] = this["lt2"] ?: "#F8FAFC"
                }

                val layoutCache = HashMap<String, LayoutDefaults>()
                fun loadLayoutDefaults(xmlPath: String, resolveMaster: Boolean): LayoutDefaults {
                    val key = xmlPath.lowercase()
                    layoutCache[key]?.let { return it }
                    val entry = entryMap[key] ?: return LayoutDefaults()
                    val rels = entryMap[buildRelsPathFor(xmlPath).lowercase()]?.let { rEntry ->
                        zip.getInputStream(rEntry).use { parseRelationships(BoundedInputStream(it, 256 * 1024), xmlPath) }
                    }.orEmpty()
                    val masterDefaults = if (resolveMaster) {
                        rels.values.firstOrNull { it.contains("slideMasters/", ignoreCase = true) }
                            ?.let { loadLayoutDefaults(it, resolveMaster = false) }
                    } else null
                    val parsed = zip.getInputStream(entry).use { lStream ->
                        parseLayoutOrMasterDefaults(
                            input = BoundedInputStream(lStream, 512 * 1024),
                            rels = rels,
                            validEntryPaths = entryMap.keys,
                            themeColors = themeColors
                        )
                    }
                    val merged = if (masterDefaults != null) masterDefaults.mergeWith(parsed) else parsed
                    layoutCache[key] = merged
                    return merged
                }

                val slideWidthEmu = presMeta?.slideWidthEmu?.takeIf { it > 0L }
                    ?: PptxPreviewPolicy.DEFAULT_SLIDE_WIDTH_EMU
                val slideHeightEmu = presMeta?.slideHeightEmu?.takeIf { it > 0L }
                    ?: PptxPreviewPolicy.DEFAULT_SLIDE_HEIGHT_EMU

                val orderedSlidePaths: List<Pair<Int?, String>> = run {
                    val fromPres = presMeta?.slideRelIds
                        ?.mapNotNull { relId -> presRels[relId] }
                        ?.filter { path -> entryMap.containsKey(path.lowercase()) }
                        .orEmpty()
                    if (fromPres.isNotEmpty()) {
                        fromPres.map { path ->
                            val fallbackNum = SLIDE_XML_REGEX.matchEntire(path)?.groupValues?.get(1)?.toIntOrNull()
                            fallbackNum to path
                        }
                    } else {
                        slideNumberedEntries.map { (num, path) -> num to path }
                    }
                }

                val totalInArchive = orderedSlidePaths.size
                val truncated = totalInArchive > maxSlides
                val limited = orderedSlidePaths.take(maxSlides)
                val outSlides = ArrayList<ExtractedSlide>(limited.size)
                var remainingBytes = maxTotalBytes

                for ((index, pair) in limited.withIndex()) {
                    val (slideFileNum, slidePath) = pair
                    val entry = entryMap[slidePath.lowercase()] ?: continue
                    if (remainingBytes <= 0) {
                        return PresentationDeck(
                            slides = outSlides,
                            formatLabel = file.extension.uppercase(),
                            truncated = true,
                            note = null,
                            sourceFilePath = file.absolutePath,
                            slideWidthEmu = slideWidthEmu,
                            slideHeightEmu = slideHeightEmu,
                            totalSlideCountInArchive = totalInArchive
                        )
                    }

                    val relsPath = buildRelsPathFor(slidePath).lowercase()
                    val slideRels = entryMap[relsPath]?.let { rEntry ->
                        zip.getInputStream(rEntry).use { rStream ->
                            parseRelationships(BoundedInputStream(rStream, 256 * 1024), slidePath)
                        }
                    }.orEmpty()

                    val layoutDefaults = slideRels.values
                        .firstOrNull { it.contains("slideLayouts/", ignoreCase = true) }
                        ?.let { loadLayoutDefaults(it, resolveMaster = true) }
                        ?: LayoutDefaults()

                    val parsedSlide = zip.getInputStream(entry).use { stream ->
                        parseOoxmlSlideXml(
                            input = BoundedInputStream(stream, minOf(remainingBytes, 2 * 1024 * 1024)),
                            slideRels = slideRels,
                            validEntryPaths = entryMap.keys,
                            slideWidthEmu = slideWidthEmu,
                            slideHeightEmu = slideHeightEmu,
                            themeColors = themeColors,
                            layoutDefaults = layoutDefaults,
                            chartMetadataResolver = { chartPath ->
                                val cEntry = entryMap[chartPath.lowercase()]
                                if (cEntry != null && remainingBytes > 8_192) {
                                    zip.getInputStream(cEntry).use { cStream ->
                                        parseChartMeta(BoundedInputStream(cStream, 256 * 1024))
                                    }
                                } else null
                            }
                        )
                    }
                    remainingBytes -= (entry.size.coerceIn(0L, 2_000_000L)).toInt()

                    val notesRelEntry = parsedSlide.notesTargetPath?.lowercase()?.let { entryMap[it] }
                        ?: slideFileNum?.let { notesMap[it] }
                    val notes = notesRelEntry?.let { nEntry ->
                        if (remainingBytes > 8_192) {
                            zip.getInputStream(nEntry).use { nStream ->
                                parseDrawingMlParagraphs(BoundedInputStream(nStream, 512 * 1024))
                                    .filter { !it.matches(Regex("^\\d+$")) }
                                    .joinToString("\n")
                            }
                        } else ""
                    }.orEmpty()

                    val paragraphs = parsedSlide.allParagraphs
                    val title = parsedSlide.titleParagraph?.take(120)
                        ?: paragraphs.firstOrNull()?.take(120)
                        ?: "Slide ${index + 1}"
                    val body = if (parsedSlide.titleParagraph != null) {
                        var dropped = false
                        paragraphs.filter { p ->
                            if (!dropped && p == parsedSlide.titleParagraph) {
                                dropped = true
                                false
                            } else true
                        }
                    } else if (paragraphs.size > 1) {
                        paragraphs.drop(1)
                    } else {
                        emptyList()
                    }

                    outSlides.add(
                        ExtractedSlide(
                            slideNumber = index + 1,
                            title = title,
                            bodyParagraphs = body,
                            speakerNotes = notes,
                            slideWidthEmu = slideWidthEmu,
                            slideHeightEmu = slideHeightEmu,
                            backgroundHex = parsedSlide.backgroundHex,
                            backgroundImageEntry = parsedSlide.backgroundImageEntry,
                            imageElements = parsedSlide.images,
                            textBoxes = parsedSlide.textBoxes,
                            tables = parsedSlide.tables,
                            charts = parsedSlide.charts
                        )
                    )
                }

                PresentationDeck(
                    slides = outSlides,
                    formatLabel = file.extension.uppercase(),
                    truncated = truncated,
                    note = if (outSlides.isEmpty()) "No slides could be read from this presentation." else null,
                    sourceFilePath = file.absolutePath,
                    slideWidthEmu = slideWidthEmu,
                    slideHeightEmu = slideHeightEmu,
                    totalSlideCountInArchive = totalInArchive
                )
            }
        }.getOrElse { err ->
            PresentationDeck(
                slides = emptyList(),
                formatLabel = file.extension.uppercase(),
                note = err.message ?: "Could not parse presentation archive.",
                sourceFilePath = file.absolutePath
            )
        }
    }

    private fun buildRelsPathFor(xmlPath: String): String {
        val norm = normalizeZipPath(xmlPath)
        val dir = norm.substringBeforeLast('/', "")
        val name = norm.substringAfterLast('/')
        return if (dir.isEmpty()) "_rels/$name.rels" else "$dir/_rels/$name.rels"
    }

    private data class PresentationMetadata(
        val slideWidthEmu: Long,
        val slideHeightEmu: Long,
        val slideRelIds: List<String>
    )

    private fun parsePresentationXml(input: InputStream): PresentationMetadata {
        var widthEmu = PptxPreviewPolicy.DEFAULT_SLIDE_WIDTH_EMU
        var heightEmu = PptxPreviewPolicy.DEFAULT_SLIDE_HEIGHT_EMU
        val relIds = mutableListOf<String>()

        val handler = object : DefaultHandler() {
            override fun startElement(uri: String?, localName: String?, qName: String, attributes: Attributes?) {
                val local = qName.substringAfterLast(':')
                when (local) {
                    "sldSz" -> {
                        val cx = attributes?.getValue("cx")?.toLongOrNull()
                        val cy = attributes?.getValue("cy")?.toLongOrNull()
                        if (cx != null && cx > 0L) widthEmu = cx
                        if (cy != null && cy > 0L) heightEmu = cy
                    }
                    "sldId" -> {
                        val rId = attributes?.getValue("r:id")
                            ?: attributes?.getValue("id")
                        if (!rId.isNullOrBlank()) relIds.add(rId)
                    }
                }
            }
        }
        runCatching { createSafeSaxParser().parse(input, handler) }
        return PresentationMetadata(widthEmu, heightEmu, relIds)
    }

    internal data class RelationshipEntry(val id: String, val target: String, val isNotes: Boolean)

    private fun parseRelationships(input: InputStream, ownerXmlPath: String): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        val handler = object : DefaultHandler() {
            override fun startElement(uri: String?, localName: String?, qName: String, attributes: Attributes?) {
                if (qName.substringAfterLast(':') != "Relationship") return
                val mode = attributes?.getValue("TargetMode")
                if (mode.equals("External", ignoreCase = true)) return
                val id = attributes?.getValue("Id")?.trim().orEmpty()
                val target = attributes?.getValue("Target")?.trim().orEmpty()
                if (id.isNotEmpty() && target.isNotEmpty()) {
                    map[id] = resolveRelationshipTarget(ownerXmlPath, target)
                }
            }
        }
        runCatching { createSafeSaxParser().parse(input, handler) }
        return map
    }

    private data class EmuTransform(
        var offX: Long = 0L,
        var offY: Long = 0L,
        var extCx: Long = 0L,
        var extCy: Long = 0L,
        var chOffX: Long = 0L,
        var chOffY: Long = 0L,
        var chExtCx: Long = 0L,
        var chExtCy: Long = 0L,
        var hasOff: Boolean = false,
        var hasExt: Boolean = false
    ) {
        fun resolveInSlide(groupStack: List<EmuTransform>): EmuBox {
            var x = offX.toDouble()
            var y = offY.toDouble()
            var cx = extCx.toDouble()
            var cy = extCy.toDouble()
            for (idx in groupStack.lastIndex downTo 0) {
                val g = groupStack[idx]
                if (g.hasExt && g.extCx > 0L && g.extCy > 0L) {
                    val scaleX = if (g.chExtCx > 0L) g.extCx.toDouble() / g.chExtCx.toDouble() else 1.0
                    val scaleY = if (g.chExtCy > 0L) g.extCy.toDouble() / g.chExtCy.toDouble() else 1.0
                    x = g.offX + (x - g.chOffX) * scaleX
                    y = g.offY + (y - g.chOffY) * scaleY
                    cx *= scaleX
                    cy *= scaleY
                }
            }
            return EmuBox(x, y, cx, cy)
        }
    }

    private data class EmuBox(val x: Double, val y: Double, val cx: Double, val cy: Double) {
        fun toNormalizedRect(slideW: Long, slideH: Long): NormalizedRect? {
            if (cx <= 0.0 || cy <= 0.0 || slideW <= 0L || slideH <= 0L) return null
            val rawLeft = (x / slideW.toDouble()).toFloat()
            val rawTop = (y / slideH.toDouble()).toFloat()
            val rawRight = ((x + cx) / slideW.toDouble()).toFloat()
            val rawBottom = ((y + cy) / slideH.toDouble()).toFloat()
            val left = rawLeft.coerceIn(0f, 1f)
            val top = rawTop.coerceIn(0f, 1f)
            val right = rawRight.coerceIn(0f, 1f)
            val bottom = rawBottom.coerceIn(0f, 1f)
            val width = (right - left).coerceIn(0f, 1f)
            val height = (bottom - top).coerceIn(0f, 1f)
            if (width <= 0.002f || height <= 0.002f) return null
            return NormalizedRect(left = left, top = top, width = width, height = height)
        }
    }

    private data class ParsedOoxmlSlide(
        val allParagraphs: List<String>,
        val titleParagraph: String?,
        val backgroundHex: String?,
        val backgroundImageEntry: String?,
        val images: List<SlideImageElement>,
        val textBoxes: List<SlideTextBox>,
        val tables: List<SlideTable>,
        val charts: List<SlideChartPlaceholder>,
        val notesTargetPath: String?
    )

    private data class ChartMeta(val title: String?, val chartTypeHint: String)

    private enum class AltContentMode { BETWEEN, CHOICE, FALLBACK }

    private data class AltContentFrame(
        var mode: AltContentMode = AltContentMode.BETWEEN,
        var choiceStartOutputCount: Int = 0,
        var choiceProducedContent: Boolean = false
    )

    private fun parseChartMeta(input: InputStream): ChartMeta? {
        var foundTitle: String? = null
        var inTitle = false
        var inTitleText = false
        val titleBuf = StringBuilder()
        var typeHint = "Chart"

        val handler = object : DefaultHandler() {
            override fun startElement(uri: String?, localName: String?, qName: String, attributes: Attributes?) {
                val local = qName.substringAfterLast(':')
                when (local) {
                    "title" -> inTitle = true
                    "t" -> if (inTitle) inTitleText = true
                    "barChart", "bar3DChart" -> typeHint = "Bar Chart"
                    "lineChart", "line3DChart" -> typeHint = "Line Chart"
                    "pieChart", "pie3DChart", "doughnutChart" -> typeHint = "Pie Chart"
                    "areaChart", "area3DChart" -> typeHint = "Area Chart"
                    "scatterChart", "bubbleChart" -> typeHint = "Scatter Chart"
                    "radarChart" -> typeHint = "Radar Chart"
                }
            }

            override fun characters(ch: CharArray, start: Int, length: Int) {
                if (inTitle && inTitleText && length > 0) {
                    titleBuf.append(ch, start, length)
                }
            }

            override fun endElement(uri: String?, localName: String?, qName: String) {
                val local = qName.substringAfterLast(':')
                when (local) {
                    "t" -> inTitleText = false
                    "title" -> {
                        inTitle = false
                        val cleaned = titleBuf.toString().trim()
                        if (cleaned.isNotEmpty() && foundTitle == null) {
                            foundTitle = cleaned
                        }
                        titleBuf.clear()
                    }
                }
            }
        }
        return runCatching {
            createSafeSaxParser().parse(input, handler)
            ChartMeta(title = foundTitle, chartTypeHint = typeHint)
        }.getOrNull()
    }

    private data class PlaceholderStyle(
        val xfrm: EmuTransform? = null,
        val fillHex: String? = null,
        val textColorHex: String? = null,
        val fontSizePt: Float? = null,
        val textAlign: SlideTextAlign? = null
    )

    private data class LayoutDefaults(
        val byTypeAndIdx: Map<Pair<String, String?>, PlaceholderStyle> = emptyMap(),
        val byTypeOnly: Map<String, PlaceholderStyle> = emptyMap(),
        val byIdxOnly: Map<String, PlaceholderStyle> = emptyMap(),
        val backgroundHex: String? = null,
        val backgroundImageEntry: String? = null
    ) {
        fun find(phType: String, phIdx: String?): PlaceholderStyle? {
            val typeKey = phType.trim().lowercase()
            val idxKey = phIdx?.trim()?.takeIf { it.isNotEmpty() }
            if (typeKey.isNotEmpty() && idxKey != null) {
                byTypeAndIdx[typeKey to idxKey]?.let { return it }
            }
            if (typeKey.isNotEmpty()) {
                byTypeOnly[typeKey]?.let { return it }
            }
            if (idxKey != null) {
                byIdxOnly[idxKey]?.let { return it }
            }
            return null
        }

        fun mergeWith(child: LayoutDefaults): LayoutDefaults {
            val mergedTypeIdx = LinkedHashMap(byTypeAndIdx).apply { putAll(child.byTypeAndIdx) }
            val mergedType = LinkedHashMap(byTypeOnly).apply { putAll(child.byTypeOnly) }
            val mergedIdx = LinkedHashMap(byIdxOnly).apply { putAll(child.byIdxOnly) }
            return LayoutDefaults(
                byTypeAndIdx = mergedTypeIdx,
                byTypeOnly = mergedType,
                byIdxOnly = mergedIdx,
                backgroundHex = child.backgroundHex ?: backgroundHex,
                backgroundImageEntry = child.backgroundImageEntry ?: backgroundImageEntry
            )
        }
    }

    private fun parseThemeColors(input: InputStream): Map<String, String> {
        val out = HashMap<String, String>()
        var inClrScheme = false
        var activeSlot: String? = null
        val handler = object : DefaultHandler() {
            override fun startElement(uri: String?, localName: String?, qName: String, attributes: Attributes?) {
                val local = qName.substringAfterLast(':')
                when {
                    local == "clrScheme" -> inClrScheme = true
                    inClrScheme && activeSlot == null && local in setOf(
                        "dk1", "lt1", "dk2", "lt2", "accent1", "accent2", "accent3", "accent4", "accent5", "accent6", "hlink", "folHlink"
                    ) -> activeSlot = local
                    inClrScheme && activeSlot != null && local == "srgbClr" -> {
                        normalizeHexOrNull(attributes?.getValue("val"))?.let { hex ->
                            out.putIfAbsent(activeSlot!!, hex)
                        }
                    }
                    inClrScheme && activeSlot != null && local == "sysClr" -> {
                        normalizeHexOrNull(attributes?.getValue("lastClr"))?.let { hex ->
                            out.putIfAbsent(activeSlot!!, hex)
                        }
                    }
                }
            }

            override fun endElement(uri: String?, localName: String?, qName: String) {
                val local = qName.substringAfterLast(':')
                when (local) {
                    "clrScheme" -> {
                        inClrScheme = false
                        activeSlot = null
                    }
                    activeSlot -> activeSlot = null
                }
            }
        }
        runCatching { createSafeSaxParser().parse(input, handler) }
        return out
    }

    private fun parseLayoutOrMasterDefaults(
        input: InputStream,
        rels: Map<String, String>,
        validEntryPaths: Set<String>,
        themeColors: Map<String, String>
    ): LayoutDefaults {
        val byTypeAndIdx = LinkedHashMap<Pair<String, String?>, PlaceholderStyle>()
        val byTypeOnly = LinkedHashMap<String, PlaceholderStyle>()
        val byIdxOnly = LinkedHashMap<String, PlaceholderStyle>()
        var backgroundHex: String? = null
        var backgroundImageEntry: String? = null

        var inBg = false
        var inBgPr = false
        var inBgRef = false
        var inGradFill = false
        var inSp = false
        var inSpPr = false
        var inTxBody = false
        var spPlaceholderType = ""
        var spPlaceholderIdx: String? = null
        var spXfrm: EmuTransform? = null
        var spFillHex: String? = null
        var spTextColorHex: String? = null
        var spFontPt: Float? = null
        var spTextAlign: SlideTextAlign? = null

        val handler = object : DefaultHandler() {
            override fun startElement(uri: String?, localName: String?, qName: String, attributes: Attributes?) {
                val local = qName.substringAfterLast(':')
                when (local) {
                    "bg" -> if (!inSp) inBg = true
                    "bgPr" -> if (inBg) inBgPr = true
                    "bgRef" -> if (inBg) inBgRef = true
                    "gradFill" -> if (inBgPr) inGradFill = true
                    "sp" -> {
                        inSp = true
                        inSpPr = false
                        inTxBody = false
                        spPlaceholderType = ""
                        spPlaceholderIdx = null
                        spXfrm = null
                        spFillHex = null
                        spTextColorHex = null
                        spFontPt = null
                        spTextAlign = null
                    }
                    "ph" -> if (inSp) {
                        spPlaceholderType = attributes?.getValue("type")?.trim()?.lowercase().orEmpty()
                        spPlaceholderIdx = attributes?.getValue("idx")?.trim()?.takeIf { it.isNotEmpty() }
                    }
                    "spPr" -> if (inSp) inSpPr = true
                    "txBody" -> if (inSp) inTxBody = true
                    "xfrm" -> if (inSp && inSpPr && spXfrm == null) spXfrm = EmuTransform()
                    "off" -> if (inSp && inSpPr) {
                        spXfrm?.apply {
                            offX = attributes?.getValue("x")?.toLongOrNull() ?: 0L
                            offY = attributes?.getValue("y")?.toLongOrNull() ?: 0L
                            hasOff = true
                        }
                    }
                    "ext" -> if (inSp && inSpPr) {
                        spXfrm?.apply {
                            extCx = attributes?.getValue("cx")?.toLongOrNull() ?: 0L
                            extCy = attributes?.getValue("cy")?.toLongOrNull() ?: 0L
                            hasExt = true
                        }
                    }
                    "blip" -> if (inBgPr && backgroundImageEntry == null) {
                        val embed = attributes?.getValue("r:embed")?.trim() ?: attributes?.getValue("embed")?.trim()
                        if (!embed.isNullOrBlank()) {
                            val resolved = rels[embed]
                            if (resolved != null && validEntryPaths.contains(resolved.lowercase())) {
                                backgroundImageEntry = resolved
                            }
                        }
                    }
                    "srgbClr", "schemeClr" -> {
                        val hex = if (local == "srgbClr") {
                            normalizeHexOrNull(attributes?.getValue("val"))
                        } else {
                            themeColors[attributes?.getValue("val")?.trim().orEmpty()]
                        }
                        if (hex != null) {
                            when {
                                (inBgPr || inGradFill || inBgRef) && backgroundHex == null -> backgroundHex = hex
                                inSp && inSpPr && spFillHex == null -> spFillHex = hex
                                inSp && inTxBody && spTextColorHex == null -> spTextColorHex = hex
                            }
                        }
                    }
                    "pPr", "defRPr", "rPr" -> if (inSp && inTxBody) {
                        if (local == "pPr" && spTextAlign == null) {
                            spTextAlign = when (attributes?.getValue("algn")?.trim()?.lowercase()) {
                                "ctr" -> SlideTextAlign.CENTER
                                "r" -> SlideTextAlign.END
                                "just" -> SlideTextAlign.JUSTIFY
                                "l" -> SlideTextAlign.START
                                else -> null
                            }
                        }
                        val sz = attributes?.getValue("sz")?.toFloatOrNull()?.div(100f)
                        if (sz != null && sz > 4f) {
                            spFontPt = maxOf(spFontPt ?: 0f, sz)
                        }
                    }
                }
            }

            override fun endElement(uri: String?, localName: String?, qName: String) {
                when (qName.substringAfterLast(':')) {
                    "spPr" -> inSpPr = false
                    "txBody" -> inTxBody = false
                    "gradFill" -> inGradFill = false
                    "bgPr" -> inBgPr = false
                    "bgRef" -> inBgRef = false
                    "bg" -> inBg = false
                    "sp" -> {
                        val hasType = spPlaceholderType.isNotEmpty()
                        val hasIdx = spPlaceholderIdx != null
                        if (hasType || hasIdx) {
                            val style = PlaceholderStyle(
                                xfrm = spXfrm?.takeIf { it.hasExt },
                                fillHex = spFillHex,
                                textColorHex = spTextColorHex,
                                fontSizePt = spFontPt,
                                textAlign = spTextAlign
                            )
                            if (hasType && hasIdx) {
                                byTypeAndIdx.putIfAbsent(spPlaceholderType to spPlaceholderIdx, style)
                            }
                            if (hasType) {
                                byTypeOnly.putIfAbsent(spPlaceholderType, style)
                            }
                            if (hasIdx) {
                                byIdxOnly.putIfAbsent(spPlaceholderIdx!!, style)
                            }
                        }
                        inSp = false
                    }
                }
            }
        }
        runCatching { createSafeSaxParser().parse(input, handler) }
        return LayoutDefaults(
            byTypeAndIdx = byTypeAndIdx,
            byTypeOnly = byTypeOnly,
            byIdxOnly = byIdxOnly,
            backgroundHex = backgroundHex,
            backgroundImageEntry = backgroundImageEntry
        )
    }

    private fun normalizeHexOrNull(raw: String?): String? {
        val clean = raw?.trim()?.removePrefix("#").orEmpty()
        return if (HEX_COLOR_REGEX.matches(clean)) "#${clean.uppercase()}" else null
    }

    private fun parseImageCropRect(attributes: Attributes?): ImageCropRect {
        val rawL = ((attributes?.getValue("l")?.toFloatOrNull() ?: 0f) / 100_000f).coerceIn(0f, 0.90f)
        val rawT = ((attributes?.getValue("t")?.toFloatOrNull() ?: 0f) / 100_000f).coerceIn(0f, 0.90f)
        val rawR = ((attributes?.getValue("r")?.toFloatOrNull() ?: 0f) / 100_000f).coerceIn(0f, 0.90f)
        val rawB = ((attributes?.getValue("b")?.toFloatOrNull() ?: 0f) / 100_000f).coerceIn(0f, 0.90f)
        val l = rawL.coerceAtMost(0.45f)
        val r = rawR.coerceAtMost(0.90f - l).coerceAtMost(0.45f)
        val t = rawT.coerceAtMost(0.45f)
        val b = rawB.coerceAtMost(0.90f - t).coerceAtMost(0.45f)
        return ImageCropRect(left = l, top = t, right = r, bottom = b)
    }

    private fun synthesizeFallbackPlaceholderBox(
        placeholderType: String,
        slideWidthEmu: Long,
        slideHeightEmu: Long,
        fallbackSlotIndex: Int
    ): NormalizedRect {
        val lower = placeholderType.lowercase()
        val rect = when {
            lower == "title" || lower == "ctrtitle" -> NormalizedRect(0.06f, 0.06f, 0.88f, 0.16f)
            lower == "subtitle" -> NormalizedRect(0.08f, 0.24f, 0.84f, 0.14f)
            lower == "dt" || lower == "ftr" || lower == "sldnum" -> NormalizedRect(0.06f, 0.90f, 0.88f, 0.06f)
            else -> {
                val top = (0.24f + (fallbackSlotIndex.coerceAtMost(3) * 0.16f)).coerceAtMost(0.72f)
                NormalizedRect(0.06f, top, 0.88f, (0.90f - top).coerceAtLeast(0.16f))
            }
        }
        return EmuBox(
            x = rect.left * slideWidthEmu.toDouble(),
            y = rect.top * slideHeightEmu.toDouble(),
            cx = rect.width * slideWidthEmu.toDouble(),
            cy = rect.height * slideHeightEmu.toDouble()
        ).toNormalizedRect(slideWidthEmu, slideHeightEmu) ?: rect
    }

    private fun parseOoxmlSlideXml(
        input: InputStream,
        slideRels: Map<String, String>,
        validEntryPaths: Set<String>,
        slideWidthEmu: Long,
        slideHeightEmu: Long,
        themeColors: Map<String, String> = emptyMap(),
        layoutDefaults: LayoutDefaults = LayoutDefaults(),
        chartMetadataResolver: (String) -> ChartMeta? = { null }
    ): ParsedOoxmlSlide {
        val allParagraphs = mutableListOf<String>()
        var titleParagraph: String? = null
        var backgroundHex: String? = null
        var backgroundImageEntry: String? = null
        val images = mutableListOf<SlideImageElement>()
        val textBoxes = mutableListOf<SlideTextBox>()
        val tables = mutableListOf<SlideTable>()
        val charts = mutableListOf<SlideChartPlaceholder>()
        val notesTargetPath = slideRels.values.firstOrNull { it.contains("notesSlides/", ignoreCase = true) }

        val groupStack = mutableListOf<EmuTransform>()
        val altContentStack = mutableListOf<AltContentFrame>()

        fun outputCount(): Int =
            images.size + textBoxes.size + tables.size + charts.size + allParagraphs.size

        fun isSkippedByAltContent(): Boolean =
            altContentStack.any { it.mode == AltContentMode.FALLBACK && it.choiceProducedContent }

        var inBg = false
        var inBgPr = false
        var inBgRef = false
        var inGradFill = false

        var inPic = false
        var picDesc = ""
        var picEmbedId: String? = null
        var picCrop = ImageCropRect()
        var picXfrm: EmuTransform? = null
        var picInBlipFill = false
        var picInSpPr = false

        var inSp = false
        var spDesc = ""
        var spPlaceholderType = ""
        var spPlaceholderIdx: String? = null
        var spXfrm: EmuTransform? = null
        var spInSpPr = false
        var spInBlipFill = false
        var spEmbedId: String? = null
        var spCrop = ImageCropRect()
        var spFillHex: String? = null
        var spInTxBody = false
        var spParagraphs = mutableListOf<String>()
        var spMaxFontPt: Float? = null
        var spAnyBold = false
        var spAnyItalic = false
        var spTextColorHex: String? = null
        var spTextAlign: SlideTextAlign? = null
        var fallbackBodySlot = 0

        var inGraphicFrame = false
        var gfDesc = ""
        var gfXfrm: EmuTransform? = null
        var inTbl = false
        var tblGridWidths = mutableListOf<Long>()
        var tblRows = mutableListOf<List<String>>()
        var tblSpans = mutableListOf<MutableList<TableCellSpan>>()
        var currentTblRow: MutableList<String>? = null
        var currentSpanRow: MutableList<TableCellSpan>? = null
        var inTc = false
        var tcGridSpan = 1
        var tcRowSpan = 1
        var tcVMerge = false
        var tcHMerge = false
        var tcParagraphs = mutableListOf<String>()
        var inChart = false
        var chartRelId: String? = null

        var inTextRun = false
        val currentParagraph = StringBuilder()

        var grpSpPrDepth = 0
        var currentGroupXfrm: EmuTransform? = null

        val handler = object : DefaultHandler() {
            override fun startElement(uri: String?, localName: String?, qName: String, attributes: Attributes?) {
                val local = qName.substringAfterLast(':')
                when (local) {
                    "AlternateContent" -> {
                        if (!isSkippedByAltContent()) {
                            altContentStack.add(AltContentFrame())
                        } else {
                            // Keep stack balanced even inside skipped fallback
                            altContentStack.add(AltContentFrame(mode = AltContentMode.FALLBACK, choiceProducedContent = true))
                        }
                        return
                    }
                    "Choice" -> {
                        altContentStack.lastOrNull()?.let { frame ->
                            frame.mode = AltContentMode.CHOICE
                            frame.choiceStartOutputCount = outputCount()
                        }
                        return
                    }
                    "Fallback" -> {
                        altContentStack.lastOrNull()?.let { frame ->
                            frame.mode = AltContentMode.FALLBACK
                        }
                        return
                    }
                }
                if (isSkippedByAltContent()) return

                when (local) {
                    "bg" -> if (!inSp && !inPic && !inGraphicFrame) inBg = true
                    "bgPr" -> if (inBg) inBgPr = true
                    "bgRef" -> if (inBg) inBgRef = true
                    "gradFill" -> if (inBgPr) inGradFill = true
                    "grpSp" -> if (!inPic && !inSp && !inGraphicFrame) {
                        groupStack.add(EmuTransform())
                    }
                    "grpSpPr" -> if (groupStack.isNotEmpty() && !inSp && !inPic && !inGraphicFrame) {
                        grpSpPrDepth++
                        if (grpSpPrDepth == 1) {
                            currentGroupXfrm = groupStack.last()
                        }
                    }
                    "pic" -> {
                        inPic = true
                        picDesc = ""
                        picEmbedId = null
                        picCrop = ImageCropRect()
                        picXfrm = null
                        picInBlipFill = false
                        picInSpPr = false
                    }
                    "sp" -> {
                        inSp = true
                        spDesc = ""
                        spPlaceholderType = ""
                        spPlaceholderIdx = null
                        spXfrm = null
                        spInSpPr = false
                        spInBlipFill = false
                        spEmbedId = null
                        spCrop = ImageCropRect()
                        spFillHex = null
                        spInTxBody = false
                        spParagraphs = mutableListOf()
                        spMaxFontPt = null
                        spAnyBold = false
                        spAnyItalic = false
                        spTextColorHex = null
                        spTextAlign = null
                    }
                    "graphicFrame" -> if (!inSp && !inPic) {
                        inGraphicFrame = true
                        gfDesc = ""
                        gfXfrm = null
                        inTbl = false
                        tblGridWidths = mutableListOf()
                        tblRows = mutableListOf()
                        tblSpans = mutableListOf()
                        currentTblRow = null
                        currentSpanRow = null
                        inTc = false
                        tcParagraphs = mutableListOf()
                        inChart = false
                        chartRelId = null
                    }
                    "cNvPr" -> {
                        val d = attributes?.getValue("descr")?.trim().orEmpty()
                        val n = attributes?.getValue("name")?.trim().orEmpty()
                        val label = d.ifEmpty { n }
                        when {
                            inPic && picDesc.isEmpty() -> picDesc = label
                            inSp && spDesc.isEmpty() -> spDesc = label
                            inGraphicFrame && !inTbl && !inChart && gfDesc.isEmpty() -> gfDesc = label
                        }
                    }
                    "ph" -> {
                        if (inSp) {
                            spPlaceholderType = attributes?.getValue("type")?.trim().orEmpty()
                            spPlaceholderIdx = attributes?.getValue("idx")?.trim()?.takeIf { it.isNotEmpty() }
                        }
                    }
                    "blipFill" -> {
                        if (inPic) picInBlipFill = true
                        else if (inSp && spInSpPr) spInBlipFill = true
                    }
                    "blip" -> {
                        val embed = attributes?.getValue("r:embed")?.trim()
                            ?: attributes?.getValue("embed")?.trim()
                        if (!embed.isNullOrBlank()) {
                            when {
                                inPic && picInBlipFill && picEmbedId == null -> picEmbedId = embed
                                inSp && spInBlipFill && spEmbedId == null -> spEmbedId = embed
                                inBgPr && backgroundImageEntry == null -> {
                                    val resolved = slideRels[embed]
                                    if (resolved != null && validEntryPaths.contains(resolved.lowercase())) {
                                        backgroundImageEntry = resolved
                                    }
                                }
                            }
                        }
                    }
                    "srcRect" -> {
                        if (inPic && picInBlipFill) {
                            picCrop = parseImageCropRect(attributes)
                        } else if (inSp && spInBlipFill) {
                            spCrop = parseImageCropRect(attributes)
                        }
                    }
                    "spPr" -> {
                        if (inPic) picInSpPr = true
                        else if (inSp) spInSpPr = true
                    }
                    "xfrm" -> {
                        when {
                            inPic && picInSpPr && picXfrm == null -> picXfrm = EmuTransform()
                            inSp && spInSpPr && spXfrm == null -> spXfrm = EmuTransform()
                            inGraphicFrame && !inTbl && !inChart && gfXfrm == null -> gfXfrm = EmuTransform()
                            grpSpPrDepth > 0 && groupStack.isNotEmpty() -> currentGroupXfrm = groupStack.last()
                        }
                    }
                    "off" -> {
                        val x = attributes?.getValue("x")?.toLongOrNull() ?: 0L
                        val y = attributes?.getValue("y")?.toLongOrNull() ?: 0L
                        val target = when {
                            inPic && picInSpPr -> picXfrm
                            inSp && spInSpPr -> spXfrm
                            inGraphicFrame && !inTbl && !inChart -> gfXfrm
                            grpSpPrDepth > 0 -> currentGroupXfrm
                            else -> null
                        }
                        target?.apply {
                            offX = x
                            offY = y
                            hasOff = true
                        }
                    }
                    "ext" -> {
                        val cx = attributes?.getValue("cx")?.toLongOrNull() ?: 0L
                        val cy = attributes?.getValue("cy")?.toLongOrNull() ?: 0L
                        val target = when {
                            inPic && picInSpPr -> picXfrm
                            inSp && spInSpPr -> spXfrm
                            inGraphicFrame && !inTbl && !inChart -> gfXfrm
                            grpSpPrDepth > 0 -> currentGroupXfrm
                            else -> null
                        }
                        target?.apply {
                            extCx = cx
                            extCy = cy
                            hasExt = true
                        }
                    }
                    "chOff" -> {
                        if (grpSpPrDepth > 0 && currentGroupXfrm != null) {
                            currentGroupXfrm?.chOffX = attributes?.getValue("x")?.toLongOrNull() ?: 0L
                            currentGroupXfrm?.chOffY = attributes?.getValue("y")?.toLongOrNull() ?: 0L
                        }
                    }
                    "chExt" -> {
                        if (grpSpPrDepth > 0 && currentGroupXfrm != null) {
                            currentGroupXfrm?.chExtCx = attributes?.getValue("cx")?.toLongOrNull() ?: 0L
                            currentGroupXfrm?.chExtCy = attributes?.getValue("cy")?.toLongOrNull() ?: 0L
                        }
                    }
                    "srgbClr", "schemeClr" -> {
                        val hex = if (local == "srgbClr") {
                            normalizeHexOrNull(attributes?.getValue("val"))
                        } else {
                            themeColors[attributes?.getValue("val")?.trim().orEmpty()]
                        }
                        if (hex != null) {
                            when {
                                (inBgPr || inGradFill || inBgRef) && backgroundHex == null -> backgroundHex = hex
                                inSp && spInSpPr && spFillHex == null -> spFillHex = hex
                                inSp && spInTxBody && spTextColorHex == null -> spTextColorHex = hex
                            }
                        }
                    }
                    "tbl" -> if (inGraphicFrame) {
                        inTbl = true
                        tblGridWidths = mutableListOf()
                        tblRows = mutableListOf()
                        tblSpans = mutableListOf()
                    }
                    "gridCol" -> if (inGraphicFrame && inTbl) {
                        val w = attributes?.getValue("w")?.toLongOrNull()?.coerceAtLeast(1L)
                        if (w != null) tblGridWidths.add(w)
                    }
                    "tr" -> if (inGraphicFrame && inTbl) {
                        currentTblRow = mutableListOf()
                        currentSpanRow = mutableListOf()
                    }
                    "tc" -> if (inGraphicFrame && inTbl && currentTblRow != null) {
                        inTc = true
                        tcGridSpan = (attributes?.getValue("gridSpan")?.toIntOrNull() ?: 1).coerceAtLeast(1)
                        tcRowSpan = (attributes?.getValue("rowSpan")?.toIntOrNull() ?: 1).coerceAtLeast(1)
                        val vm = attributes?.getValue("vMerge")?.trim()?.lowercase()
                        tcVMerge = vm == "1" || vm == "true"
                        val hm = attributes?.getValue("hMerge")?.trim()?.lowercase()
                        tcHMerge = hm == "1" || hm == "true"
                        tcParagraphs = mutableListOf()
                    }
                    "chart" -> if (inGraphicFrame) {
                        inChart = true
                        if (chartRelId == null) {
                            chartRelId = attributes?.getValue("r:id")?.trim()
                                ?: attributes?.getValue("id")?.trim()
                        }
                    }
                    "txBody" -> if (inSp) spInTxBody = true
                    "p" -> if ((inSp && spInTxBody) || (inGraphicFrame && inTbl && inTc)) {
                        currentParagraph.clear()
                    }
                    "pPr" -> if (inSp && spInTxBody && spTextAlign == null) {
                        val algn = attributes?.getValue("algn")?.trim()?.lowercase()
                        spTextAlign = when (algn) {
                            "ctr" -> SlideTextAlign.CENTER
                            "r" -> SlideTextAlign.END
                            "just" -> SlideTextAlign.JUSTIFY
                            "l" -> SlideTextAlign.START
                            else -> null
                        }
                    }
                    "rPr" -> if (inSp && spInTxBody) {
                        val sz = attributes?.getValue("sz")?.toFloatOrNull()?.div(100f)
                        if (sz != null && sz > 4f) {
                            spMaxFontPt = maxOf(spMaxFontPt ?: 0f, sz)
                        }
                        if (attributes?.getValue("b") == "1" || attributes?.getValue("b") == "true") {
                            spAnyBold = true
                        }
                        if (attributes?.getValue("i") == "1" || attributes?.getValue("i") == "true") {
                            spAnyItalic = true
                        }
                    }
                    "t" -> if ((inSp && spInTxBody) || (inGraphicFrame && inTbl && inTc)) {
                        inTextRun = true
                    }
                    "br" -> if (((inSp && spInTxBody) || (inGraphicFrame && inTbl && inTc)) && currentParagraph.isNotEmpty()) {
                        currentParagraph.append('\n')
                    }
                }
            }

            override fun characters(ch: CharArray, start: Int, length: Int) {
                if (!isSkippedByAltContent() && inTextRun && length > 0) {
                    currentParagraph.append(ch, start, length)
                }
            }

            override fun endElement(uri: String?, localName: String?, qName: String) {
                val local = qName.substringAfterLast(':')
                when (local) {
                    "AlternateContent" -> {
                        if (altContentStack.isNotEmpty()) altContentStack.removeAt(altContentStack.lastIndex)
                        return
                    }
                    "Choice" -> {
                        altContentStack.lastOrNull()?.let { frame ->
                            frame.choiceProducedContent = outputCount() > frame.choiceStartOutputCount
                            frame.mode = AltContentMode.BETWEEN
                        }
                        return
                    }
                    "Fallback" -> {
                        altContentStack.lastOrNull()?.let { frame ->
                            frame.mode = AltContentMode.BETWEEN
                        }
                        return
                    }
                }
                if (isSkippedByAltContent()) return

                when (local) {
                    "t" -> inTextRun = false
                    "p" -> {
                        if ((inSp && spInTxBody) || (inGraphicFrame && inTbl && inTc)) {
                            val clean = currentParagraph.toString().trim()
                            if (clean.isNotEmpty()) {
                                allParagraphs.add(clean)
                                if (inSp && spInTxBody) {
                                    spParagraphs.add(clean)
                                } else if (inGraphicFrame && inTbl && inTc) {
                                    tcParagraphs.add(clean)
                                }
                            }
                            currentParagraph.clear()
                        }
                    }
                    "tc" -> {
                        if (inGraphicFrame && inTbl && inTc) {
                            val rowCells = currentTblRow
                            val spanCells = currentSpanRow
                            if (rowCells != null && spanCells != null) {
                                val colIdx = rowCells.size
                                val text = if (tcHMerge || tcVMerge) "" else tcParagraphs.joinToString(" ").trim()
                                rowCells.add(text)
                                if (tcHMerge) {
                                    spanCells.add(TableCellSpan(rowSpan = 1, colSpan = 1, isMergedContinuation = true))
                                    // If preceding cell didn't set gridSpan explicitly, expand its colSpan
                                    var k = colIdx - 1
                                    while (k >= 0 && spanCells[k].isMergedContinuation) k--
                                    if (k >= 0 && spanCells[k].colSpan <= colIdx - k) {
                                        spanCells[k] = spanCells[k].copy(colSpan = colIdx - k + 1)
                                    }
                                } else if (tcVMerge) {
                                    spanCells.add(TableCellSpan(rowSpan = 1, colSpan = 1, isMergedContinuation = true))
                                    var rAbove = tblSpans.lastIndex
                                    while (rAbove >= 0) {
                                        val aboveRow = tblSpans[rAbove]
                                        if (colIdx < aboveRow.size && !aboveRow[colIdx].isMergedContinuation) {
                                            val needed = (tblSpans.size - rAbove) + 1
                                            if (aboveRow[colIdx].rowSpan < needed) {
                                                aboveRow[colIdx] = aboveRow[colIdx].copy(rowSpan = needed)
                                            }
                                            break
                                        }
                                        rAbove--
                                    }
                                } else {
                                    spanCells.add(TableCellSpan(rowSpan = tcRowSpan, colSpan = tcGridSpan, isMergedContinuation = false))
                                }
                            }
                            inTc = false
                            tcParagraphs = mutableListOf()
                        }
                    }
                    "tr" -> {
                        if (inGraphicFrame && inTbl) {
                            currentTblRow?.let { row ->
                                if (row.isNotEmpty()) {
                                    tblRows.add(row.toList())
                                    tblSpans.add(currentSpanRow?.toMutableList() ?: mutableListOf())
                                }
                            }
                            currentTblRow = null
                            currentSpanRow = null
                        }
                    }
                    "tbl" -> if (inGraphicFrame) inTbl = false
                    "txBody" -> spInTxBody = false
                    "spPr" -> {
                        picInSpPr = false
                        spInSpPr = false
                        spInBlipFill = false
                    }
                    "blipFill" -> {
                        picInBlipFill = false
                        spInBlipFill = false
                    }
                    "gradFill" -> inGradFill = false
                    "bgPr" -> inBgPr = false
                    "bgRef" -> inBgRef = false
                    "bg" -> inBg = false
                    "grpSpPr" -> {
                        if (grpSpPrDepth > 0) grpSpPrDepth--
                        if (grpSpPrDepth == 0) currentGroupXfrm = null
                    }
                    "grpSp" -> if (groupStack.isNotEmpty() && !inPic && !inSp && !inGraphicFrame) {
                        groupStack.removeAt(groupStack.lastIndex)
                    }
                    "pic" -> {
                        val embed = picEmbedId
                        val xfrm = picXfrm
                        if (embed != null && xfrm != null && xfrm.hasExt) {
                            val resolved = slideRels[embed]
                            if (resolved != null && validEntryPaths.contains(resolved.lowercase())) {
                                val box = xfrm.resolveInSlide(groupStack)
                                box.toNormalizedRect(slideWidthEmu, slideHeightEmu)?.let { rect ->
                                    images.add(
                                        SlideImageElement(
                                            mediaEntryPath = resolved,
                                            bounds = rect,
                                            crop = picCrop,
                                            description = picDesc
                                        )
                                    )
                                }
                            }
                        }
                        inPic = false
                    }
                    "sp" -> {
                        val inherited = layoutDefaults.find(spPlaceholderType, spPlaceholderIdx)
                        val isTitleShape = spPlaceholderType.equals("title", ignoreCase = true) ||
                            spPlaceholderType.equals("ctrTitle", ignoreCase = true)
                        if (isTitleShape && titleParagraph == null && spParagraphs.isNotEmpty()) {
                            titleParagraph = spParagraphs.first()
                        }
                        val resolvedXfrm = spXfrm?.takeIf { it.hasExt } ?: inherited?.xfrm?.takeIf { it.hasExt }
                        val resolvedRect = resolvedXfrm
                            ?.resolveInSlide(groupStack)
                            ?.toNormalizedRect(slideWidthEmu, slideHeightEmu)
                            ?: if (spParagraphs.isNotEmpty() || spEmbedId != null) {
                                val slot = if (isTitleShape || spPlaceholderType.equals("subTitle", true)) 0 else fallbackBodySlot++
                                synthesizeFallbackPlaceholderBox(spPlaceholderType, slideWidthEmu, slideHeightEmu, slot)
                            } else null

                        resolvedRect?.let { rect ->
                            val shapeEmbed = spEmbedId
                            if (shapeEmbed != null) {
                                val resolved = slideRels[shapeEmbed]
                                if (resolved != null && validEntryPaths.contains(resolved.lowercase())) {
                                    images.add(
                                        SlideImageElement(
                                            mediaEntryPath = resolved,
                                            bounds = rect,
                                            crop = spCrop,
                                            description = spDesc
                                        )
                                    )
                                }
                            }
                            if (spParagraphs.isNotEmpty()) {
                                val effectiveAlign = spTextAlign
                                    ?: inherited?.textAlign
                                    ?: if (spPlaceholderType.equals("ctrTitle", ignoreCase = true)) {
                                        SlideTextAlign.CENTER
                                    } else {
                                        SlideTextAlign.START
                                    }
                                textBoxes.add(
                                    SlideTextBox(
                                        bounds = rect,
                                        paragraphs = spParagraphs.toList(),
                                        isTitle = isTitleShape || ((spMaxFontPt ?: inherited?.fontSizePt ?: 0f) >= 24f && textBoxes.none { it.isTitle }),
                                        fontSizeSpHint = spMaxFontPt ?: inherited?.fontSizePt,
                                        isBoldHint = spAnyBold || isTitleShape,
                                        isItalicHint = spAnyItalic,
                                        fillHex = spFillHex ?: inherited?.fillHex,
                                        textColorHex = spTextColorHex ?: inherited?.textColorHex,
                                        alignCenter = effectiveAlign == SlideTextAlign.CENTER,
                                        textAlign = effectiveAlign
                                    )
                                )
                            }
                        }
                        inSp = false
                    }
                    "graphicFrame" -> {
                        val xfrm = gfXfrm
                        if (xfrm != null && xfrm.hasExt) {
                            val box = xfrm.resolveInSlide(groupStack)
                            box.toNormalizedRect(slideWidthEmu, slideHeightEmu)?.let { rect ->
                                if (tblRows.isNotEmpty()) {
                                    val totalGrid = tblGridWidths.sum().toFloat()
                                    val colFractions = if (tblGridWidths.isNotEmpty() && totalGrid > 0f) {
                                        tblGridWidths.map { it.toFloat() / totalGrid }
                                    } else {
                                        emptyList()
                                    }
                                    tables.add(
                                        SlideTable(
                                            bounds = rect,
                                            rows = tblRows.toList(),
                                            columnWidthFractions = colFractions,
                                            cellSpans = tblSpans.map { it.toList() }
                                        )
                                    )
                                } else if (inChart) {
                                    val resolvedChart = chartRelId?.let { slideRels[it] }
                                    val meta = resolvedChart?.let(chartMetadataResolver)
                                    val chartTitle = meta?.title?.takeIf { it.isNotBlank() }
                                        ?: gfDesc.takeIf { it.isNotBlank() }
                                        ?: meta?.chartTypeHint
                                        ?: "Chart"
                                    val typeHint = meta?.chartTypeHint ?: "Chart"
                                    charts.add(
                                        SlideChartPlaceholder(
                                            bounds = rect,
                                            title = chartTitle,
                                            chartTypeHint = typeHint
                                        )
                                    )
                                    if (allParagraphs.none { it == chartTitle }) {
                                        allParagraphs.add(chartTitle)
                                    }
                                }
                                Unit
                            }
                        }
                        inGraphicFrame = false
                        inTbl = false
                        inChart = false
                    }
                }
            }
        }
        createSafeSaxParser().parse(input, handler)
        return ParsedOoxmlSlide(
            allParagraphs = allParagraphs,
            titleParagraph = titleParagraph,
            backgroundHex = backgroundHex ?: layoutDefaults.backgroundHex,
            backgroundImageEntry = backgroundImageEntry ?: layoutDefaults.backgroundImageEntry,
            images = images,
            textBoxes = textBoxes,
            tables = tables,
            charts = charts,
            notesTargetPath = notesTargetPath
        )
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
                    ?: return PresentationDeck(
                        slides = emptyList(),
                        formatLabel = "ODP",
                        note = "Missing content.xml in presentation.",
                        sourceFilePath = file.absolutePath,
                        isTextOnlyFormat = true
                    )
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
                        truncated = truncated || slides.size >= maxSlides,
                        sourceFilePath = file.absolutePath,
                        isTextOnlyFormat = true
                    )
                }
            }
        }.getOrElse { err ->
            PresentationDeck(
                slides = emptyList(),
                formatLabel = "ODP",
                note = err.message ?: "Could not parse ODP presentation.",
                sourceFilePath = file.absolutePath,
                isTextOnlyFormat = true
            )
        }
    }

    private fun extractLegacyPpt(file: File, maxSlides: Int): PresentationDeck {
        if (!Ole2CompoundFile.isOle2File(file)) {
            return PresentationDeck(
                slides = emptyList(),
                formatLabel = "PPT",
                note = "File is not a valid legacy PowerPoint OLE2 document.",
                isTextOnlyFormat = true
            )
        }
        return runCatching {
            Ole2CompoundFile.open(file).use { cfb ->
                val streamBytes = cfb.openStream("PowerPoint Document", PptxPreviewPolicy.MAX_PPT_STREAM_BYTES)
                    ?: return PresentationDeck(
                        slides = emptyList(),
                        formatLabel = "PPT",
                        note = "PowerPoint Document stream missing in this .ppt file.",
                        isTextOnlyFormat = true
                    )
                parsePowerPointDocumentStream(streamBytes, maxSlides)
            }
        }.getOrElse { err ->
            PresentationDeck(
                slides = emptyList(),
                formatLabel = "PPT",
                note = err.message ?: "Unable to read legacy PowerPoint binary stream.",
                isTextOnlyFormat = true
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
            return PresentationDeck(emptyList(), "PPT", note = "PowerPoint stream is empty.", isTextOnlyFormat = true)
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
            note = if (builtSlides.isEmpty()) "No readable text slides found in this .ppt file." else null,
            isTextOnlyFormat = true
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
