package com.example.ui.preview.pdf

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.webkit.JavascriptInterface
import android.widget.Toast
import com.example.core.format.PdfPagePixelSize
import com.example.ui.preview.viewers.PdfPageSearchMatch
import com.example.ui.preview.viewers.PdfSearchSnapshot
import org.json.JSONArray
import org.json.JSONObject

/** Lifecycle-guarded JavaScript bridge for the bundled PDF.js reader. */
internal class PdfJsBridge(
    context: Context,
    private val isCurrent: () -> Boolean,
    private val onReady: () -> Unit,
    private val onDocumentLoaded: (Int) -> Unit,
    private val onPageChanged: (Int, Int) -> Unit,
    private val onSearchSnapshot: (PdfSearchSnapshot, Boolean) -> Unit,
    private val onSearchError: (String) -> Unit,
    private val onPasswordRequired: (Int) -> Unit,
    private val onError: (String) -> Unit,
    private val onSingleTap: () -> Unit,
    private val onDoubleTap: () -> Unit = {},
    private val onScrollProgress: (Float, Int, Int) -> Unit = { _, _, _ -> },
    private val onPageRenderFailed: (Int, String) -> Unit = { _, _ -> },
    private val onRouteSample: (List<PdfPagePixelSize>) -> Unit = {},
    private val getPdfByteLength: () -> Long = { 0L }
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val appContext = context.applicationContext

    private inline fun postIfCurrent(crossinline action: () -> Unit) {
        mainHandler.post {
            if (isCurrent()) action()
        }
    }

    @JavascriptInterface
    fun getPdfByteLength(): Long = if (isCurrent()) getPdfByteLength.invoke() else 0L

    @JavascriptInterface
    fun onPdfSearchReady(@Suppress("UNUSED_PARAMETER") status: String) = postIfCurrent {
        onReady()
    }

    @JavascriptInterface
    fun onPdfDocumentLoaded(pageCount: Int) = postIfCurrent {
        onDocumentLoaded(pageCount)
    }

    @JavascriptInterface
    fun onPdfPageChanged(page: Int, pageCount: Int) = postIfCurrent {
        onPageChanged(page, pageCount)
    }

    @JavascriptInterface
    fun onPdfScrollProgress(progress: Float, page: Int, pageCount: Int) = postIfCurrent {
        val safe = if (progress.isNaN()) 0f else progress.coerceIn(0f, 1f)
        onScrollProgress(safe, page, pageCount)
    }

    @JavascriptInterface
    fun onPdfSearchResults(payload: String) {
        runCatching {
            val json = JSONObject(payload)
            val jsonMatches = json.optJSONArray("matches") ?: JSONArray()
            val matches = buildList {
                for (index in 0 until jsonMatches.length()) {
                    val matchJson = jsonMatches.optJSONObject(index) ?: continue
                    add(PdfPageSearchMatch(matchJson.optInt("pageNumber")))
                }
            }
            val snapshot = PdfSearchSnapshot(
                count = json.optInt("count"),
                truncated = json.optBoolean("truncated"),
                matches = matches
            )
            val searching = json.optBoolean("searching")
            postIfCurrent { onSearchSnapshot(snapshot, searching) }
        }.onFailure { error ->
            Log.w("PdfJsReader", "Could not read search results", error)
        }
    }

    @JavascriptInterface
    fun onPdfSearchError(payload: String) {
        val message = runCatching { JSONObject(payload).optString("message") }
            .getOrDefault("PDF text search failed")
        postIfCurrent { onSearchError(message) }
    }

    @JavascriptInterface
    fun onPdfPasswordRequired(reason: Int) = postIfCurrent {
        onPasswordRequired(reason)
    }

    @JavascriptInterface
    fun onPdfError(message: String) = postIfCurrent {
        onError(message.ifBlank { "This PDF could not be opened." })
        Toast.makeText(appContext, "Could not open PDF", Toast.LENGTH_SHORT).show()
    }

    @JavascriptInterface
    fun onPdfPageRenderFailed(page: Int, reason: String) = postIfCurrent {
        onPageRenderFailed(page, reason.ifBlank { "Page render failed" })
    }

    @JavascriptInterface
    fun onPdfRouteSample(payload: String) {
        val samples = runCatching {
            val arr = JSONArray(payload)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val w = obj.optInt("width", 0)
                    val h = obj.optInt("height", 0)
                    if (w > 0 && h > 0) add(PdfPagePixelSize(w, h))
                }
            }
        }.getOrDefault(emptyList())
        if (samples.isNotEmpty()) {
            postIfCurrent { onRouteSample(samples) }
        }
    }

    @JavascriptInterface
    fun onPdfSingleTap() = postIfCurrent {
        onSingleTap()
    }

    @JavascriptInterface
    fun onPdfDoubleTap() = postIfCurrent {
        onDoubleTap()
    }
}
