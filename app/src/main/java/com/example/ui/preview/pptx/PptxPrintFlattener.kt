package com.example.ui.preview.pptx

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.example.core.format.PptxPreviewPolicy
import com.example.core.format.PptxPrintPolicy
import com.example.core.format.PresentationSlideExtractor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

interface PptxPrintFlattenHandle {
    fun cancel()
}

/**
 * Renders an entire presentation (`.pptx`, `.pptm`, `.ppsx`, `.potx`, `.potm`, `.odp`, `.otp`, `.ppt`)
 * slide-by-slide onto a single reused bounded [Bitmap] via [SlideGraphicsPainter] into an
 * offline [PdfDocument] at `cacheDir/print/<name>-print.pdf` for system printing.
 */
internal fun flattenPresentationForPrint(
    context: Context,
    presentationFile: File,
    jobName: String,
    onProgress: (currentSlide: Int, totalSlides: Int) -> Unit,
    onSuccess: (File) -> Unit,
    onError: (String) -> Unit
): PptxPrintFlattenHandle {
    val appContext = context.applicationContext
    val mainHandler = Handler(Looper.getMainLooper())
    val cancelled = AtomicBoolean(false)
    val finished = AtomicBoolean(false)
    val workerExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "pptx-print-flattener").apply { isDaemon = true }
    }
    val workerScope = CoroutineScope(workerExecutor.asCoroutineDispatcher())
    val outFile = PptxPrintPolicy.buildTempPrintFile(appContext.cacheDir, jobName)

    fun shutdownWorker() {
        runCatching { workerScope.cancel() }
        runCatching { workerExecutor.shutdown() }
    }

    val handle = object : PptxPrintFlattenHandle {
        override fun cancel() {
            if (!cancelled.compareAndSet(false, true)) return
            if (finished.compareAndSet(false, true)) {
                workerScope.launch {
                    PptxPrintPolicy.cleanupTempPrintFile(outFile)
                    shutdownWorker()
                }
            }
        }
    }

    if (!presentationFile.isFile || presentationFile.length() <= 0L) {
        if (finished.compareAndSet(false, true)) {
            shutdownWorker()
            mainHandler.post { onError("Source presentation file is unavailable") }
        }
        return handle
    }

    workerScope.launch {
        var pdfDocument: PdfDocument? = null
        var reusableBitmap: Bitmap? = null
        var mediaLoader: PptxSlideMediaLoader? = null

        try {
            val deck = PresentationSlideExtractor.extract(
                file = presentationFile,
                maxSlides = PptxPreviewPolicy.HARD_SLIDE_LIMIT,
                maxTotalBytes = 20 * 1024 * 1024
            )
            if (cancelled.get()) return@launch

            val printableSlides = if (deck.slides.isNotEmpty()) {
                deck.slides
            } else {
                listOf(
                    PresentationSlideExtractor.ExtractedSlide(
                        slideNumber = 1,
                        title = jobName.ifBlank { presentationFile.nameWithoutExtension }.ifBlank { "Presentation" },
                        bodyParagraphs = listOf(deck.note ?: "No printable slide content could be extracted.")
                    )
                )
            }
            val totalSlides = printableSlides.size

            mediaLoader = PptxSlideMediaLoader(
                deckFile = presentationFile,
                maxBudgetBytes = PptxPreviewPolicy.LOW_RAM_SLIDE_BITMAP_LRU_BUDGET_BYTES
            )
            pdfDocument = PdfDocument()
            outFile.parentFile?.mkdirs()
            if (outFile.exists()) outFile.delete()

            val pagePaint = Paint(Paint.FILTER_BITMAP_FLAG)

            printableSlides.forEachIndexed { idx, slide ->
                if (cancelled.get()) return@launch
                val slideNumber = idx + 1
                mainHandler.post {
                    if (!cancelled.get() && !finished.get()) {
                        onProgress(slideNumber, totalSlides)
                    }
                }

                val (pageWidthPt, pageHeightPt) = PptxPrintPolicy.computeSlidePdfPageSizePt(
                    slideWidthEmu = slide.slideWidthEmu,
                    slideHeightEmu = slide.slideHeightEmu
                )
                val pixelSize = PptxPrintPolicy.computeSlideBitmapSizePx(pageWidthPt, pageHeightPt)

                val existing = reusableBitmap
                val slideBitmap = if (existing == null ||
                    existing.isRecycled ||
                    existing.width != pixelSize.widthPx ||
                    existing.height != pixelSize.heightPx
                ) {
                    if (existing != null && !existing.isRecycled) {
                        existing.recycle()
                    }
                    Bitmap.createBitmap(
                        pixelSize.widthPx,
                        pixelSize.heightPx,
                        Bitmap.Config.ARGB_8888
                    ).also { reusableBitmap = it }
                } else {
                    existing
                }

                val slideCanvas = Canvas(slideBitmap)
                SlideGraphicsPainter.paintSlide(
                    canvas = slideCanvas,
                    widthPx = pixelSize.widthPx,
                    heightPx = pixelSize.heightPx,
                    slide = slide,
                    mediaLoader = mediaLoader
                )

                val pageInfo = PdfDocument.PageInfo.Builder(pageWidthPt, pageHeightPt, slideNumber).create()
                val pdfPage = pdfDocument.startPage(pageInfo)
                try {
                    pdfPage.canvas.drawBitmap(
                        slideBitmap,
                        null,
                        RectF(0f, 0f, pageWidthPt.toFloat(), pageHeightPt.toFloat()),
                        pagePaint
                    )
                } finally {
                    pdfDocument.finishPage(pdfPage)
                }
            }

            if (cancelled.get()) return@launch

            FileOutputStream(outFile).use { fos ->
                pdfDocument.writeTo(fos)
                fos.flush()
            }

            if (finished.compareAndSet(false, true)) {
                mainHandler.post { onSuccess(outFile) }
            }
        } catch (t: Throwable) {
            if (!cancelled.get() && finished.compareAndSet(false, true)) {
                Log.w("PptxPrintFlattener", "Failed flattening ${presentationFile.name}", t)
                PptxPrintPolicy.cleanupTempPrintFile(outFile)
                mainHandler.post {
                    onError(t.message ?: PptxPrintPolicy.PRINT_ERROR_TOAST)
                }
            }
        } finally {
            runCatching { pdfDocument?.close() }
            runCatching { reusableBitmap?.recycle() }
            runCatching { mediaLoader?.clear() }
            if (cancelled.get()) {
                PptxPrintPolicy.cleanupTempPrintFile(outFile)
            }
            shutdownWorker()
        }
    }

    return handle
}
