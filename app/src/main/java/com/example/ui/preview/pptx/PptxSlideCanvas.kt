package com.example.ui.preview.pptx

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.format.PresentationSlideExtractor
import kotlin.math.roundToInt

/**
 * Aspect-accurate slide canvas rendering OOXML backgrounds, lazy EMU-positioned `<p:pic>`
 * bitmaps (decoded only within the active window), and positioned `<p:sp>` text boxes,
 * with a clean typographic fallback for text-only `.ppt` / `.odp` slides.
 */
@Composable
internal fun PptxSlideCanvas(
    slide: PresentationSlideExtractor.ExtractedSlide,
    mediaLoader: PptxSlideMediaLoader?,
    shouldDecodeImages: Boolean,
    isDarkSurfaceFallback: Boolean,
    searchQuery: String = "",
    modifier: Modifier = Modifier
) {
    val slideAspect = remember(slide.slideWidthEmu, slide.slideHeightEmu) {
        val w = slide.slideWidthEmu.coerceAtLeast(1L).toFloat()
        val h = slide.slideHeightEmu.coerceAtLeast(1L).toFloat()
        (w / h).coerceIn(0.6f, 2.4f)
    }

    val explicitBgColor = remember(slide.backgroundHex) { parseSafeHexColor(slide.backgroundHex) }
    val slideBgColor = explicitBgColor ?: if (isDarkSurfaceFallback) Color(0xFF181C24) else Color.White
    val autoInkColor = if (slideBgColor.luminance() < 0.42f) Color(0xFFF8FAFC) else Color(0xFF0F172A)
    val autoMutedInk = if (slideBgColor.luminance() < 0.42f) Color(0xFFCBD5E1) else Color(0xFF475569)
    val accentColor = if (slideBgColor.luminance() < 0.42f) Color(0xFF60A5FA) else Color(0xFF2563EB)

    BoxWithConstraints(
        modifier = modifier
            .aspectRatio(slideAspect)
            .background(slideBgColor)
    ) {
        val density = LocalDensity.current
        val stageW = maxWidth
        val stageH = maxHeight
        val stageWPx = with(density) { stageW.toPx().roundToInt().coerceAtLeast(128) }
        val stageHPx = with(density) { stageH.toPx().roundToInt().coerceAtLeast(128) }
        val fontScale = (stageW.value / 420f).coerceIn(0.55f, 2.15f)

        // Optional slide background bitmap
        val bgEntry = slide.backgroundImageEntry
        if (!bgEntry.isNullOrBlank() && mediaLoader != null) {
            SlideMediaBitmapImage(
                mediaLoader = mediaLoader,
                slideNumber = slide.slideNumber,
                entryPath = bgEntry,
                crop = PresentationSlideExtractor.ImageCropRect(),
                targetWidthPx = stageWPx,
                targetHeightPx = stageHPx,
                shouldDecode = shouldDecodeImages,
                contentDescription = "Slide ${slide.slideNumber} background",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }

        val hasVisualLayout = slide.imageElements.isNotEmpty() || slide.textBoxes.isNotEmpty()
        if (hasVisualLayout) {
            // Render embedded images at EMU positions
            slide.imageElements.forEach { image ->
                val imgW = (stageW * image.bounds.width).coerceAtLeast(8.dp)
                val imgH = (stageH * image.bounds.height).coerceAtLeast(8.dp)
                val targetW = with(density) { imgW.toPx().roundToInt().coerceAtLeast(64) }
                val targetH = with(density) { imgH.toPx().roundToInt().coerceAtLeast(64) }

                Box(
                    modifier = Modifier
                        .offset(x = stageW * image.bounds.left, y = stageH * image.bounds.top)
                        .size(width = imgW, height = imgH)
                        .clip(RoundedCornerShape(3.dp))
                ) {
                    if (mediaLoader != null) {
                        SlideMediaBitmapImage(
                            mediaLoader = mediaLoader,
                            slideNumber = slide.slideNumber,
                            entryPath = image.mediaEntryPath,
                            crop = image.crop,
                            targetWidthPx = targetW,
                            targetHeightPx = targetH,
                            shouldDecode = shouldDecodeImages,
                            contentDescription = image.description.ifBlank { "Slide ${slide.slideNumber} image" },
                            contentScale = ContentScale.FillBounds,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color(0xFFE2E8F0).copy(alpha = 0.55f))
                        )
                    }
                }
            }

            // Render positioned text boxes
            slide.textBoxes.forEach { textBox ->
                val boxW = (stageW * textBox.bounds.width).coerceAtLeast(24.dp)
                val boxH = (stageH * textBox.bounds.height).coerceAtLeast(16.dp)
                val boxBg = parseSafeHexColor(textBox.fillHex)
                val effectiveInk = parseSafeHexColor(textBox.textColorHex)?.let { explicit ->
                    // Ensure readable contrast if text color clashes with effective background
                    val against = boxBg ?: slideBgColor
                    if (kotlin.math.abs(explicit.luminance() - against.luminance()) < 0.22f) {
                        if (against.luminance() < 0.42f) Color(0xFFF8FAFC) else Color(0xFF0F172A)
                    } else {
                        explicit
                    }
                } ?: if (boxBg != null) {
                    if (boxBg.luminance() < 0.42f) Color(0xFFF8FAFC) else Color(0xFF0F172A)
                } else {
                    autoInkColor
                }

                val basePt = textBox.fontSizeSpHint ?: if (textBox.isTitle) 24f else 15f
                val scaledSp = (basePt * 0.62f * fontScale).coerceIn(
                    if (textBox.isTitle) 13f else 9.5f,
                    if (textBox.isTitle) 28f else 19f
                )

                Column(
                    verticalArrangement = Arrangement.spacedBy((4f * fontScale).dp),
                    modifier = Modifier
                        .offset(x = stageW * textBox.bounds.left, y = stageH * textBox.bounds.top)
                        .size(width = boxW, height = boxH)
                        .then(if (boxBg != null) Modifier.background(boxBg, RoundedCornerShape(4.dp)) else Modifier)
                        .padding(horizontal = (4f * fontScale).dp, vertical = (2f * fontScale).dp)
                ) {
                    textBox.paragraphs.forEachIndexed { idx, para ->
                        val isHeadingPara = textBox.isTitle && idx == 0
                        Text(
                            text = highlightQueryText(para, searchQuery, accentColor),
                            fontFamily = if (isHeadingPara) FontFamily.Serif else FontFamily.SansSerif,
                            fontSize = scaledSp.sp,
                            lineHeight = (scaledSp * 1.28f).sp,
                            fontWeight = if (textBox.isBoldHint || isHeadingPara) FontWeight.SemiBold else FontWeight.Normal,
                            color = effectiveInk,
                            textAlign = if (textBox.alignCenter) TextAlign.Center else TextAlign.Start,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        } else {
            // Structured 16:9 folio layout for .ppt / .odp or text-only slides
            val padH = (22f * fontScale).coerceIn(14f, 36f).dp
            val padV = (18f * fontScale).coerceIn(12f, 28f).dp
            val titleSp = (18f * fontScale).coerceIn(14f, 26f)
            val bodySp = (13f * fontScale).coerceIn(10.5f, 18f)

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = padH, vertical = padV),
                verticalArrangement = Arrangement.spacedBy((9f * fontScale).dp)
            ) {
                Text(
                    text = highlightQueryText(slide.title, searchQuery, accentColor),
                    fontFamily = FontFamily.Serif,
                    fontSize = titleSp.sp,
                    lineHeight = (titleSp * 1.26f).sp,
                    fontWeight = FontWeight.Bold,
                    color = autoInkColor,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
                slide.bodyParagraphs.take(8).forEach { para ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy((8f * fontScale).dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Box(
                            modifier = Modifier
                                .padding(top = (bodySp * 0.45f).dp)
                                .size((5f * fontScale).coerceIn(4f, 7f).dp)
                                .clip(CircleShape)
                                .background(accentColor)
                        )
                        Text(
                            text = highlightQueryText(para, searchQuery, accentColor),
                            fontSize = bodySp.sp,
                            lineHeight = (bodySp * 1.38f).sp,
                            color = autoMutedInk,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SlideMediaBitmapImage(
    mediaLoader: PptxSlideMediaLoader,
    slideNumber: Int,
    entryPath: String,
    crop: PresentationSlideExtractor.ImageCropRect,
    targetWidthPx: Int,
    targetHeightPx: Int,
    shouldDecode: Boolean,
    contentDescription: String,
    contentScale: ContentScale,
    modifier: Modifier = Modifier
) {
    var bitmap by remember(slideNumber, entryPath, targetWidthPx) {
        mutableStateOf<ImageBitmap?>(mediaLoader.getCached(slideNumber, entryPath, targetWidthPx))
    }

    LaunchedEffect(slideNumber, entryPath, targetWidthPx, shouldDecode) {
        if (shouldDecode && bitmap == null) {
            bitmap = mediaLoader.loadOrGetBitmap(
                slideNumber = slideNumber,
                entryPath = entryPath,
                crop = crop,
                targetWidthPx = targetWidthPx,
                targetHeightPx = targetHeightPx
            )
        }
    }

    val loaded = bitmap
    if (loaded != null) {
        Image(
            bitmap = loaded,
            contentDescription = contentDescription,
            contentScale = contentScale,
            modifier = modifier
        )
    } else {
        Box(
            modifier = modifier
                .background(Color(0xFF94A3B8).copy(alpha = 0.14f))
                .border(0.5.dp, Color(0xFF94A3B8).copy(alpha = 0.25f), RoundedCornerShape(3.dp))
        )
    }
}

private fun parseSafeHexColor(raw: String?): Color? {
    val clean = raw?.trim()?.removePrefix("#").orEmpty()
    if (clean.length != 6) return null
    val rgb = clean.toLongOrNull(16) ?: return null
    return Color((0xFF000000L or rgb).toInt())
}

private fun highlightQueryText(
    text: String,
    query: String,
    accent: Color
) = buildAnnotatedString {
    val q = query.trim()
    if (q.isEmpty()) {
        append(text)
        return@buildAnnotatedString
    }
    var cursor = 0
    while (cursor < text.length) {
        val hit = text.indexOf(q, startIndex = cursor, ignoreCase = true)
        if (hit < 0) {
            append(text.substring(cursor))
            break
        }
        if (hit > cursor) {
            append(text.substring(cursor, hit))
        }
        withStyle(
            SpanStyle(
                background = accent.copy(alpha = 0.24f),
                fontWeight = FontWeight.Bold
            )
        ) {
            append(text.substring(hit, hit + q.length))
        }
        cursor = hit + q.length
    }
}
