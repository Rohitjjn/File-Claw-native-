package com.example.ui.preview.pdf

import android.content.Context
import android.graphics.pdf.PdfRenderer
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import android.webkit.WebView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.BuildConfig
import com.example.core.format.PdfDocumentValidator
import com.example.core.format.PdfPagePixelSize
import com.example.core.format.PdfPrintAuthPolicy
import com.example.core.format.PdfRenderRoute
import com.example.core.format.PdfRenderRoutePolicy
import com.example.data.RecentFileEntity
import com.example.ui.preview.viewers.PdfSearchSnapshot
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal const val PDF_LOADING_SPINNER_TEST_TAG = "pdf-loading-spinner"
private val PdfCanvasColor = Color(0xFFF0F0F0)

/** Dedicated PDF preview surface mirroring DocxPreviewScreen's layout & loading overlay behavior. */
@Composable
fun PdfPreviewScreen(
    fileEntity: RecentFileEntity,
    viewRotation: Int = 0,
    searchQuery: String = "",
    selectedMatchIndex: Int = 0,
    scrollToPage: Int? = null,
    scrollToken: Int = 0,
    topContentOffsetPx: Float = 0f,
    onScrollToPageHandled: () -> Unit = {},
    scrubberPage: Int = 1,
    scrubberPageCount: Int = 0,
    onScrubJump: (Int) -> Unit = {},
    onSearchSnapshot: (PdfSearchSnapshot, Boolean) -> Unit = { _, _ -> },
    onSearchError: (String) -> Unit = {},
    modifier: Modifier = Modifier,
    onSingleTap: () -> Unit = {},
    onPageChanged: (Int, Int) -> Unit = { _, _ -> },
    onBackClick: () -> Unit = {}
) {
    val context = LocalContext.current
    val bookmarkKey = remember(fileEntity.path) { "bookmark_${fileEntity.path.hashCode()}" }
    val bookmarkPrefs = remember(context) {
        context.getSharedPreferences("pdf_bookmarks", Context.MODE_PRIVATE)
    }
    val savedPage = remember(fileEntity.path) { bookmarkPrefs.getInt(bookmarkKey, 0) }

    var webViewRef by remember(fileEntity.path) { mutableStateOf<WebView?>(null) }
    var isPdfReady by remember(fileEntity.path) { mutableStateOf(false) }
    var preflightPassed by remember(fileEntity.path) { mutableStateOf(false) }
    var routeResolved by remember(fileEntity.path) { mutableStateOf(false) }
    var requirePassword by remember(fileEntity.path) { mutableStateOf(false) }
    var passwordError by remember(fileEntity.path) { mutableStateOf(false) }
    var pdfPassword by remember(fileEntity.path) { mutableStateOf("") }
    var pdfErrorMessage by remember(fileEntity.path) { mutableStateOf<String?>(null) }
    var pdfReloadKey by remember(fileEntity.path) { mutableIntStateOf(0) }
    var useNativeFallback by remember(fileEntity.path) { mutableStateOf(false) }
    var lastSavedBookmark by remember(fileEntity.path) { mutableIntStateOf(-1) }
    var scrollProgress by remember(fileEntity.path) { mutableFloatStateOf(0f) }

    val scrubHandler = remember(fileEntity.path) { Handler(Looper.getMainLooper()) }
    var lastScrubDispatchMs by remember(fileEntity.path) { mutableLongStateOf(0L) }
    var pendingScrubRunnable by remember(fileEntity.path) { mutableStateOf<Runnable?>(null) }

    DisposableEffect(fileEntity.path) {
        onDispose {
            pendingScrubRunnable?.let(scrubHandler::removeCallbacks)
            pendingScrubRunnable = null
        }
    }

    LaunchedEffect(fileEntity.path, pdfReloadKey) {
        val openStartMs = SystemClock.uptimeMillis()
        preflightPassed = false
        routeResolved = false
        val file = File(fileEntity.path)
        val validation = withContext(Dispatchers.IO) { PdfDocumentValidator.validate(file) }
        if (validation.isValid) {
            val probe = withContext(Dispatchers.IO) {
                probePdfRenderRoute(context.resources.displayMetrics.density, file)
            }
            if (BuildConfig.DEBUG) {
                val totalRouteMs = SystemClock.uptimeMillis() - openStartMs
                Log.d(
                    "PDF_ROUTE",
                    "file=${fileEntity.name} route=${probe.route} probeMs=${probe.probeMs} medianArea=${probe.medianAreaPx} encrypted=${probe.isEncrypted}"
                )
                Log.d(
                    "PDF_PERF",
                    "cold-open file=${fileEntity.name} route=${probe.route} route-resolve=${probe.probeMs}ms preflight+route=${totalRouteMs}ms"
                )
            }
            useNativeFallback = (probe.route == PdfRenderRoute.NATIVE_FALLBACK)
            preflightPassed = true
            routeResolved = true
        } else {
            pdfErrorMessage = validation.errorMessage ?: "This PDF could not be opened."
            isPdfReady = false
            routeResolved = true
        }
    }

    val dispatchLiveScrub: (Float) -> Unit = { fraction ->
        val safe = fraction.coerceIn(0f, 1f)
        scrollProgress = safe
        pendingScrubRunnable?.let(scrubHandler::removeCallbacks)
        val elapsed = SystemClock.uptimeMillis() - lastScrubDispatchMs
        val task = Runnable {
            lastScrubDispatchMs = SystemClock.uptimeMillis()
            pendingScrubRunnable = null
            webViewRef?.evaluateJavascript(
                "if (window.scrollToPdfFraction) scrollToPdfFraction($safe);",
                null
            )
        }
        if (elapsed >= 16L) {
            task.run()
        } else {
            pendingScrubRunnable = task
            scrubHandler.postDelayed(task, (16L - elapsed).coerceAtLeast(1L))
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(PdfCanvasColor) // PDF is always light mode
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { translationY = topContentOffsetPx }
        ) {
            if (preflightPassed && routeResolved && pdfErrorMessage == null) {
                if (useNativeFallback) {
                    NativePdfFallbackView(
                        filePath = fileEntity.path,
                        viewRotation = viewRotation,
                        scrollToPage = scrollToPage,
                        scrollToken = scrollToken,
                        onScrollToPageHandled = onScrollToPageHandled,
                        onDocumentLoaded = { pageCount ->
                            isPdfReady = true
                            requirePassword = false
                            passwordError = false
                            pdfErrorMessage = null
                            onPageChanged(1, pageCount)
                        },
                        onPageChanged = { page, pageCount ->
                            val zeroBased = (page - 1).coerceAtLeast(0)
                            if (zeroBased != lastSavedBookmark) {
                                lastSavedBookmark = zeroBased
                                bookmarkPrefs.edit().putInt(bookmarkKey, zeroBased).apply()
                            }
                            onPageChanged(page, pageCount)
                        },
                        onSingleTap = onSingleTap,
                        onFallbackError = { message ->
                            pdfErrorMessage = message
                            isPdfReady = false
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    PdfWebViewHost(
                        filePath = fileEntity.path,
                        reloadKey = pdfReloadKey,
                        viewRotation = viewRotation,
                        searchQuery = searchQuery,
                        selectedMatchIndex = selectedMatchIndex,
                        scrollToPage = scrollToPage,
                        scrollToken = scrollToken,
                        savedPage = savedPage,
                        onScrollToPageHandled = onScrollToPageHandled,
                        onWebViewChanged = { webViewRef = it },
                        onJavascriptReady = {},
                        onDocumentLoaded = { pageCount ->
                            com.example.core.format.PdfPrintAuthPolicy.markUnlocked(
                                File(fileEntity.path),
                                pdfPassword.takeIf { it.isNotEmpty() }
                            )
                            isPdfReady = true
                            requirePassword = false
                            passwordError = false
                            pdfErrorMessage = null
                            onPageChanged(1, pageCount)
                        },
                        onPageChanged = { page, pageCount ->
                            val zeroBased = (page - 1).coerceAtLeast(0)
                            if (zeroBased != lastSavedBookmark) {
                                lastSavedBookmark = zeroBased
                                bookmarkPrefs.edit().putInt(bookmarkKey, zeroBased).apply()
                            }
                            onPageChanged(page, pageCount)
                        },
                        onSearchSnapshot = onSearchSnapshot,
                        onSearchError = onSearchError,
                        onPasswordRequired = { reason ->
                            passwordError = reason == 2
                            requirePassword = true
                        },
                        onError = { message ->
                            pdfErrorMessage = message
                            isPdfReady = false
                        },
                        onSingleTap = onSingleTap,
                        onScrollProgress = { progress, _, _ ->
                            scrollProgress = progress
                        },
                        onRendererGone = {
                            if (!requirePassword) {
                                webViewRef = null
                                isPdfReady = false
                                useNativeFallback = true
                            } else {
                                pdfErrorMessage = "The PDF renderer stopped unexpectedly."
                                isPdfReady = false
                            }
                        },
                        onPageRenderFailed = { _, _ ->
                            if (!requirePassword) {
                                webViewRef = null
                                isPdfReady = false
                                useNativeFallback = true
                            }
                        },
                        onResetFlagsForReload = {
                            isPdfReady = false
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            if (isPdfReady && pdfErrorMessage == null && !useNativeFallback && scrubberPageCount > 1) {
                PdfPageScrubber(
                    currentPage = scrubberPage.coerceIn(1, scrubberPageCount),
                    pageCount = scrubberPageCount,
                    scrollFraction = scrollProgress,
                    onScrubFraction = dispatchLiveScrub,
                    onJumpRequest = onScrubJump,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .navigationBarsPadding()
                        .padding(end = 2.dp)
                )
            }

            if (pdfErrorMessage != null) {
                PdfErrorState(
                    message = pdfErrorMessage.orEmpty(),
                    onSingleTap = onSingleTap,
                    onBackClick = onBackClick,
                    onRetryClick = {
                        pdfErrorMessage = null
                        useNativeFallback = false
                        preflightPassed = false
                        routeResolved = false
                        isPdfReady = false
                        requirePassword = false
                        passwordError = false
                        pdfReloadKey++
                    }
                )
            }
        }

        if (!isPdfReady && pdfErrorMessage == null && !requirePassword) {
            PdfLoadingOverlay()
        }

        if (requirePassword) {
            PdfPasswordDialog(
                password = pdfPassword,
                passwordError = passwordError,
                onPasswordChange = {
                    pdfPassword = it
                    passwordError = false
                },
                onSubmit = {
                    requirePassword = false
                    webViewRef?.evaluateJavascript(
                        "submitPdfPassword(${JSONObject.quote(pdfPassword)});",
                        null
                    )
                },
                onCancel = onBackClick
            )
        }
    }
}

internal data class PdfPreBootProbeResult(
    val route: PdfRenderRoute,
    val medianAreaPx: Long,
    val isEncrypted: Boolean,
    val probeMs: Long
)

/**
 * Lightweight pre-boot page-dimension probe on Dispatchers.IO: opens the PDF read-only with
 * [PdfRenderer], reads page.width/height for up to [PdfRenderRoutePolicy.SAMPLE_PAGE_LIMIT]
 * pages without rendering or allocating any bitmaps, and routes scanned/huge PDFs directly
 * to [PdfRenderRoute.NATIVE_FALLBACK] before WebView initialization.
 */
internal fun probePdfRenderRoute(displayDensity: Float, file: File): PdfPreBootProbeResult {
    val startMs = SystemClock.uptimeMillis()
    val safeDensity = displayDensity.takeIf { it.isFinite() && it > 0f } ?: 1f
    val trailerEncrypted = runCatching { PdfPrintAuthPolicy.isPdfEncrypted(file) }.getOrDefault(false)
    if (trailerEncrypted) {
        return PdfPreBootProbeResult(
            route = PdfRenderRoute.PDF_JS,
            medianAreaPx = 0L,
            isEncrypted = true,
            probeMs = SystemClock.uptimeMillis() - startMs
        )
    }
    var securityEncrypted = false
    val samples = mutableListOf<PdfPagePixelSize>()
    try {
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                val sampleCount = minOf(PdfRenderRoutePolicy.SAMPLE_PAGE_LIMIT, renderer.pageCount)
                for (i in 0 until sampleCount) {
                    renderer.openPage(i).use { page ->
                        samples += PdfPagePixelSize(
                            widthPx = (page.width * safeDensity).roundToInt().coerceAtLeast(1),
                            heightPx = (page.height * safeDensity).roundToInt().coerceAtLeast(1)
                        )
                    }
                }
            }
        }
    } catch (_: SecurityException) {
        securityEncrypted = true
    } catch (_: Exception) {
        // Corrupted or non-standard structure falls through cleanly to PDF.js error handling.
    }
    val isEncrypted = trailerEncrypted || securityEncrypted
    val medianArea = PdfRenderRoutePolicy.medianPageAreaPx(samples)
    val route = PdfRenderRoutePolicy.decideRoute(samples, isEncrypted = isEncrypted)
    return PdfPreBootProbeResult(
        route = route,
        medianAreaPx = medianArea,
        isEncrypted = isEncrypted,
        probeMs = SystemClock.uptimeMillis() - startMs
    )
}

/** Light loading surface with black progress indicator matching DocxLoadingOverlay. */
@Composable
fun PdfLoadingOverlay(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxSize(),
        color = Color.White
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(28.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            CircularProgressIndicator(
                modifier = Modifier.testTag(PDF_LOADING_SPINNER_TEST_TAG),
                color = Color.Black,
                trackColor = Color.White
            )
            Text(
                text = "Loading document",
                modifier = Modifier.padding(top = 12.dp),
                color = Color.Black,
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}

@Composable
private fun PdfErrorState(
    message: String,
    onSingleTap: () -> Unit,
    onBackClick: () -> Unit,
    onRetryClick: () -> Unit
) {
    val tapInteraction = remember { MutableInteractionSource() }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .clickable(interactionSource = tapInteraction, indication = null) { onSingleTap() }
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Outlined.Info,
            contentDescription = "PDF Error",
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(56.dp)
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = "Could not open PDF",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(24.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = onBackClick) { Text("Go Back") }
            Button(onClick = onRetryClick) { Text("Try Again") }
        }
    }
}

@Composable
private fun PdfPasswordDialog(
    password: String,
    passwordError: Boolean,
    onPasswordChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onCancel: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Password Required") },
        text = {
            Column {
                Text("This PDF is password protected.", fontSize = 14.sp)
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = password,
                    onValueChange = onPasswordChange,
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    isError = passwordError,
                    label = { Text("Password") },
                    modifier = Modifier.fillMaxWidth()
                )
                if (passwordError) {
                    Text(
                        text = "Incorrect password",
                        color = MaterialTheme.colorScheme.error,
                        fontSize = 12.sp
                    )
                }
            }
        },
        confirmButton = { Button(onClick = onSubmit) { Text("Open") } },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } }
    )
}
