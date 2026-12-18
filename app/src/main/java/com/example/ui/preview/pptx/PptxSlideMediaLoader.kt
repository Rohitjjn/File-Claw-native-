package com.example.ui.preview.pptx

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.example.core.format.PptxPreviewPolicy
import com.example.core.format.PresentationSlideExtractor
import com.example.core.format.SlideBitmapCacheKey
import com.example.core.format.SlideBitmapLruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

/**
 * Lazy, bounded media bitmap decoder and 24 MB distance-aware LRU cache for OOXML slides.
 * Decodes only images needed for the active slide window (`current ± 1`) using power-of-two
 * [BitmapFactory.Options.inSampleSize] so decoded bitmaps stay <= 1.5x display bounds.
 */
class PptxSlideMediaLoader(
    private val deckFile: File,
    maxBudgetBytes: Long = PptxPreviewPolicy.SLIDE_BITMAP_LRU_BUDGET_BYTES
) {
    private val cache = SlideBitmapLruCache<ImageBitmap>(maxBudgetBytes = maxBudgetBytes)
    private val deckKey = deckFile.absolutePath

    fun updateFocusSlide(slideNumber: Int) {
        cache.updateCurrentSlide(slideNumber)
    }

    fun getCached(
        slideNumber: Int,
        entryPath: String,
        targetWidthPx: Int
    ): ImageBitmap? {
        val bucket = bucketSize(targetWidthPx)
        return cache.get(SlideBitmapCacheKey(deckKey, slideNumber, entryPath, bucket))
    }

    suspend fun loadOrGetBitmap(
        slideNumber: Int,
        entryPath: String,
        crop: PresentationSlideExtractor.ImageCropRect = PresentationSlideExtractor.ImageCropRect(),
        targetWidthPx: Int,
        targetHeightPx: Int
    ): ImageBitmap? {
        val safeW = targetWidthPx.coerceIn(64, 2048)
        val safeH = targetHeightPx.coerceIn(64, 2048)
        val bucket = bucketSize(safeW)
        val cacheKey = SlideBitmapCacheKey(deckKey, slideNumber, entryPath, bucket)
        cache.get(cacheKey)?.let { return it }

        return withContext(Dispatchers.IO) {
            cache.get(cacheKey)?.let { return@withContext it }
            val bytes = PresentationSlideExtractor.readBoundedMediaEntry(
                file = deckFile,
                entryPath = entryPath,
                maxBytes = PptxPreviewPolicy.MAX_MEDIA_ENTRY_BYTES
            ) ?: return@withContext null

            val boundsOpts = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, boundsOpts)
            val rawW = boundsOpts.outWidth
            val rawH = boundsOpts.outHeight
            if (rawW <= 0 || rawH <= 0) return@withContext null

            val sampleSize = PptxPreviewPolicy.computeBitmapInSampleSize(
                rawWidthPx = rawW,
                rawHeightPx = rawH,
                targetWidthPx = bucket,
                targetHeightPx = safeH,
                maxOversample = PptxPreviewPolicy.MAX_BITMAP_OVERSAMPLE
            )
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = runCatching {
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
            }.getOrNull() ?: return@withContext null

            val finalBitmap = applyCropIfNeeded(decoded, crop)
            val byteCount = finalBitmap.allocationByteCount.toLong()
            val imageBitmap = finalBitmap.asImageBitmap()
            cache.put(cacheKey, imageBitmap, byteCount)
            imageBitmap
        }
    }

    /**
     * Bounded synchronous decode + crop for sequential PDF print flattening on a background worker.
     * Caller owns the returned [Bitmap] and must recycle it promptly after drawing.
     */
    fun decodeBitmapForPrint(
        entryPath: String,
        crop: PresentationSlideExtractor.ImageCropRect = PresentationSlideExtractor.ImageCropRect(),
        targetWidthPx: Int,
        targetHeightPx: Int
    ): Bitmap? {
        val safeW = targetWidthPx.coerceIn(64, PptxPreviewPolicy.MAX_MEDIA_ENTRY_BYTES.coerceAtMost(4096))
        val safeH = targetHeightPx.coerceIn(64, 4096)
        val bytes = PresentationSlideExtractor.readBoundedMediaEntry(
            file = deckFile,
            entryPath = entryPath,
            maxBytes = PptxPreviewPolicy.MAX_MEDIA_ENTRY_BYTES
        ) ?: return null

        val boundsOpts = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, boundsOpts)
        val rawW = boundsOpts.outWidth
        val rawH = boundsOpts.outHeight
        if (rawW <= 0 || rawH <= 0) return null

        val sampleSize = PptxPreviewPolicy.computeBitmapInSampleSize(
            rawWidthPx = rawW,
            rawHeightPx = rawH,
            targetWidthPx = safeW,
            targetHeightPx = safeH,
            maxOversample = PptxPreviewPolicy.MAX_BITMAP_OVERSAMPLE
        )
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = runCatching {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
        }.getOrNull() ?: return null

        return applyCropIfNeeded(decoded, crop)
    }

    fun clear() {
        cache.clear()
    }

    private fun bucketSize(px: Int): Int {
        // Snap target width to 128px buckets so resize jitter doesn't miss the cache.
        val clamped = px.coerceIn(128, 2048)
        return ((clamped + 127) / 128) * 128
    }

    private fun applyCropIfNeeded(
        bitmap: Bitmap,
        crop: PresentationSlideExtractor.ImageCropRect
    ): Bitmap {
        val hasCrop = crop.left > 0.005f || crop.top > 0.005f || crop.right > 0.005f || crop.bottom > 0.005f
        if (!hasCrop) return bitmap
        val w = bitmap.width
        val h = bitmap.height
        val x = (w * crop.left).roundToInt().coerceIn(0, (w - 1).coerceAtLeast(0))
        val y = (h * crop.top).roundToInt().coerceIn(0, (h - 1).coerceAtLeast(0))
        val rightEdge = (w * (1f - crop.right)).roundToInt().coerceIn(x + 1, w)
        val bottomEdge = (h * (1f - crop.bottom)).roundToInt().coerceIn(y + 1, h)
        val cropW = (rightEdge - x).coerceAtLeast(1)
        val cropH = (bottomEdge - y).coerceAtLeast(1)
        if (x == 0 && y == 0 && cropW == w && cropH == h) return bitmap
        val cropped = runCatching {
            Bitmap.createBitmap(bitmap, x, y, cropW, cropH)
        }.getOrNull() ?: return bitmap
        if (cropped !== bitmap && !bitmap.isRecycled) {
            bitmap.recycle()
        }
        return cropped
    }
}
