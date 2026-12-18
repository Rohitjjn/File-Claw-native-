package com.example.ui.preview.viewers

import android.content.Context
import android.os.Environment
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.example.core.archive.ArchiveActionHelper
import kotlin.math.roundToInt
import com.example.core.io.EditCopyStorage
import com.example.data.RecentFileEntity
import com.example.data.SettingEntity
import com.example.ui.component.DocumentOutlineParser
import com.example.ui.preview.viewers.ViewerScrollRequest
import com.example.ui.preview.chrome.*
import com.example.ui.preview.docx.DocxViewerState
import com.example.ui.preview.pptx.PptxViewerState
import com.example.ui.preview.editing.TextUndoStack
import com.example.ui.preview.chrome.PreviewScreenState
import com.example.ui.screens.openPdfInBrowser
import androidx.compose.ui.platform.testTag
import com.example.ui.screens.findHostActivity
import com.example.ui.screens.applyTabIndent
import com.example.ui.screens.applyMarkdownWrap
import com.example.ui.preview.operations.*
import com.example.viewmodel.MainViewModel
import com.example.ui.component.ViewerSyntaxTheme
import com.example.ui.component.ViewerAppearancePrefs
import com.example.ui.preview.viewers.PdfSearchSnapshot
import com.example.ui.screens.InViewerSearchNavigation
import com.example.ui.preview.viewers.PreviewLargeTextSearchEffects
import com.example.ui.preview.viewers.PreviewContent
import com.example.ui.preview.viewers.PreviewContentState
import com.example.ui.preview.viewers.PreviewContentActions
import com.example.ui.preview.chrome.PreviewTrayAction
import com.example.ui.preview.chrome.PreviewTrayKind
import com.example.ui.preview.chrome.PreviewTrayState
import com.example.core.format.PdfPrintAuthPolicy
import com.example.core.format.PdfPrintDecision
import com.example.core.format.PdfPrintFlattenPolicy
import com.example.core.format.PdfPrintPath
import com.example.core.format.PptxPrintPolicy
import com.example.ui.preview.pdf.FlattenPrintHandle
import com.example.ui.preview.pdf.flattenEncryptedPdfForPrint
import com.example.ui.preview.pdf.verifyPdfPasswordWithPdfJs
import com.example.ui.preview.pptx.PptxPrintFlattenHandle
import com.example.ui.preview.pptx.flattenPresentationForPrint
import com.example.utils.FilePrintHelper
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PreviewScreenSurface(
    viewModel: MainViewModel,
    fileState: MainViewModel.FileContentState,
    settings: SettingEntity,
    expandedZipPaths: Set<String>,
    activeFile: RecentFileEntity?,
    screenState: PreviewScreenState,
    isDarkTheme: Boolean,
    isHtmlFile: Boolean,
    isWebRenderActive: Boolean,
    htmlScriptsEnabled: Boolean,
    onEnableHtmlScripts: () -> Unit,
    isEditMode: Boolean,
    hasUnsavedEdits: Boolean,
    isSearchInViewerOpen: Boolean,
    inViewerSearchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    isLargeTextSearchable: Boolean,
    isFullTextLoading: Boolean,
    docxViewerState: DocxViewerState,
    pptxViewerState: PptxViewerState,
    searchFieldFocusRequester: FocusRequester,
    goToNextMatch: () -> Unit,
    goToPrevMatch: () -> Unit,
    closeInViewerSearch: () -> Unit,
    toggleInViewerSearch: () -> Unit,
    handleBack: () -> Unit,
    context: Context,
    printScope: CoroutineScope,
    editUndoStack: TextUndoStack,
    editRedoStack: TextUndoStack,
    previewCanvasColor: Color,
    modifier: Modifier
) {
    var pendingZipExtractAll by remember { mutableStateOf<Pair<RecentFileEntity, String>?>(null) }
    var runExtractInBackground by remember { mutableStateOf(false) }
    var pendingPrintAuthPdf by remember(activeFile?.path) { mutableStateOf<RecentFileEntity?>(null) }
    var printPasswordInput by remember(activeFile?.path) { mutableStateOf("") }
    var printPasswordError by remember(activeFile?.path) { mutableStateOf<String?>(null) }
    var isVerifyingPrintPassword by remember(activeFile?.path) { mutableStateOf(false) }
    var activeFlattenHandle by remember(activeFile?.path) { mutableStateOf<FlattenPrintHandle?>(null) }
    var activeFlattenedPrintFile by remember(activeFile?.path) { mutableStateOf<File?>(null) }
    var isPreparingPrint by remember(activeFile?.path) { mutableStateOf(false) }
    var flattenProgress by remember(activeFile?.path) { mutableStateOf<Pair<Int, Int>?>(null) }

    var activePptxPrintHandle by remember(activeFile?.path) { mutableStateOf<PptxPrintFlattenHandle?>(null) }
    var activePptxPrintFile by remember(activeFile?.path) { mutableStateOf<File?>(null) }
    var isPreparingPptxPrint by remember(activeFile?.path) { mutableStateOf(false) }
    var pptxPrintProgress by remember(activeFile?.path) { mutableStateOf<Pair<Int, Int>?>(null) }

    DisposableEffect(activeFile?.path) {
        onDispose {
            activeFlattenHandle?.cancel()
            activeFlattenHandle = null
            PdfPrintFlattenPolicy.cleanupTempPrintFile(activeFlattenedPrintFile)
            activeFlattenedPrintFile = null
            activePptxPrintHandle?.cancel()
            activePptxPrintHandle = null
            PptxPrintPolicy.cleanupTempPrintFile(activePptxPrintFile)
            activePptxPrintFile = null
            PdfPrintFlattenPolicy.cleanupPrintCacheDir(context.cacheDir)
        }
    }

    fun startFlattenAndPrint(entity: RecentFileEntity, password: String?) {
        if (isPreparingPrint) return
        val sourcePdf = File(entity.path)
        PdfPrintFlattenPolicy.cleanupTempPrintFile(activeFlattenedPrintFile)
        activeFlattenedPrintFile = null
        isPreparingPrint = true
        flattenProgress = 0 to 0

        runCatching {
            activeFlattenHandle = flattenEncryptedPdfForPrint(
                context = context,
                pdfFile = sourcePdf,
                jobName = entity.name,
                password = password,
                onProgress = { cur, total ->
                    flattenProgress = cur to total
                },
                onSuccess = { flattenedFile ->
                    activeFlattenHandle = null
                    isPreparingPrint = false
                    flattenProgress = null
                    activeFlattenedPrintFile = flattenedFile
                    runCatching {
                        FilePrintHelper.printPdf(
                            context = context,
                            pdfFile = flattenedFile,
                            jobName = entity.name,
                            onPrintJobFinished = {
                                PdfPrintFlattenPolicy.cleanupTempPrintFile(flattenedFile)
                                if (activeFlattenedPrintFile == flattenedFile) {
                                    activeFlattenedPrintFile = null
                                }
                            }
                        )
                    }.onFailure { err ->
                        android.util.Log.w("PreviewScreenSurface", "Print launch failed after flatten", err)
                        PdfPrintFlattenPolicy.cleanupTempPrintFile(flattenedFile)
                        if (activeFlattenedPrintFile == flattenedFile) {
                            activeFlattenedPrintFile = null
                        }
                        android.widget.Toast.makeText(
                            context,
                            PdfPrintFlattenPolicy.PRINT_ERROR_TOAST,
                            android.widget.Toast.LENGTH_SHORT
                        ).show()
                    }
                },
                onError = { reason ->
                    activeFlattenHandle = null
                    isPreparingPrint = false
                    flattenProgress = null
                    android.util.Log.w("PreviewScreenSurface", "Flatten print error for ${entity.name}: $reason")
                    if (password == null && reason.contains("password", ignoreCase = true)) {
                        printPasswordInput = ""
                        printPasswordError = null
                        isVerifyingPrintPassword = false
                        pendingPrintAuthPdf = entity
                    } else {
                        android.widget.Toast.makeText(
                            context,
                            PdfPrintFlattenPolicy.PRINT_ERROR_TOAST,
                            android.widget.Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            )
        }.onFailure { err ->
            activeFlattenHandle = null
            isPreparingPrint = false
            flattenProgress = null
            android.util.Log.w("PreviewScreenSurface", "Unable to start PDF print flatten", err)
            android.widget.Toast.makeText(
                context,
                PdfPrintFlattenPolicy.PRINT_ERROR_TOAST,
                android.widget.Toast.LENGTH_SHORT
            ).show()
        }
    }

    val launchPdfPrint: (RecentFileEntity) -> Unit = { entity ->
        if (!isPreparingPrint && pendingPrintAuthPdf == null) {
            printScope.launch {
                runCatching {
                    val pdfFile = File(entity.path)
                    val (isEncrypted, decision) = withContext(Dispatchers.IO) {
                        val encrypted = PdfPrintAuthPolicy.isPdfEncrypted(pdfFile)
                        val authDecision = PdfPrintAuthPolicy.resolvePrintDecision(pdfFile)
                        encrypted to authDecision
                    }
                    when {
                        PdfPrintFlattenPolicy.decidePrintPath(isEncrypted) == PdfPrintPath.DIRECT -> {
                            FilePrintHelper.printPdf(context, pdfFile, entity.name)
                        }
                        decision == PdfPrintDecision.ALLOW_DIRECT -> {
                            startFlattenAndPrint(entity, PdfPrintAuthPolicy.getSessionPassword(pdfFile))
                        }
                        else -> {
                            printPasswordInput = ""
                            printPasswordError = null
                            isVerifyingPrintPassword = false
                            pendingPrintAuthPdf = entity
                        }
                    }
                }.onFailure { err ->
                    android.util.Log.w("PreviewScreenSurface", "launchPdfPrint failed", err)
                    android.widget.Toast.makeText(
                        context,
                        PdfPrintFlattenPolicy.PRINT_ERROR_TOAST,
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    val launchPptxPrint: (RecentFileEntity) -> Unit = { entity ->
        if (!isPreparingPptxPrint) {
            val sourceDeck = File(entity.path)
            PptxPrintPolicy.cleanupTempPrintFile(activePptxPrintFile)
            activePptxPrintFile = null
            isPreparingPptxPrint = true
            pptxPrintProgress = 0 to 0

            runCatching {
                activePptxPrintHandle = flattenPresentationForPrint(
                    context = context,
                    presentationFile = sourceDeck,
                    jobName = entity.name,
                    onProgress = { cur, total ->
                        pptxPrintProgress = cur to total
                    },
                    onSuccess = { flattenedFile ->
                        activePptxPrintHandle = null
                        isPreparingPptxPrint = false
                        pptxPrintProgress = null
                        activePptxPrintFile = flattenedFile
                        runCatching {
                            FilePrintHelper.printPdf(
                                context = context,
                                pdfFile = flattenedFile,
                                jobName = entity.name,
                                onPrintJobFinished = {
                                    PptxPrintPolicy.cleanupTempPrintFile(flattenedFile)
                                    if (activePptxPrintFile == flattenedFile) {
                                        activePptxPrintFile = null
                                    }
                                }
                            )
                        }.onFailure { err ->
                            android.util.Log.w("PreviewScreenSurface", "Presentation print launch failed", err)
                            PptxPrintPolicy.cleanupTempPrintFile(flattenedFile)
                            if (activePptxPrintFile == flattenedFile) {
                                activePptxPrintFile = null
                            }
                            android.widget.Toast.makeText(
                                context,
                                PptxPrintPolicy.PRINT_ERROR_TOAST,
                                android.widget.Toast.LENGTH_SHORT
                            ).show()
                        }
                    },
                    onError = { reason ->
                        activePptxPrintHandle = null
                        isPreparingPptxPrint = false
                        pptxPrintProgress = null
                        android.util.Log.w("PreviewScreenSurface", "Presentation print flatten error for ${entity.name}: $reason")
                        android.widget.Toast.makeText(
                            context,
                            PptxPrintPolicy.PRINT_ERROR_TOAST,
                            android.widget.Toast.LENGTH_SHORT
                        ).show()
                    }
                )
            }.onFailure { err ->
                activePptxPrintHandle = null
                isPreparingPptxPrint = false
                pptxPrintProgress = null
                android.util.Log.w("PreviewScreenSurface", "Unable to start presentation print flatten", err)
                android.widget.Toast.makeText(
                    context,
                    PptxPrintPolicy.PRINT_ERROR_TOAST,
                    android.widget.Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    val extractProgress by viewModel.archiveExtractProgress.collectAsState()
    LaunchedEffect(extractProgress == null) {
        if (extractProgress == null) {
            runExtractInBackground = false
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {},

        containerColor = previewCanvasColor,
        modifier = modifier.testTag("file_preview_screen")
    ) { innerPadding ->
        val usesTopTranslationOffset = fileState is MainViewModel.FileContentState.DocxSuccess ||
            fileState is MainViewModel.FileContentState.PdfSuccess ||
            (fileState is MainViewModel.FileContentState.PptxSuccess && isSearchInViewerOpen)
        val density = LocalDensity.current
        val currentStatusTopPx = WindowInsets.statusBars.getTop(density)
        var latchedStatusTopPx by remember { mutableIntStateOf(currentStatusTopPx) }
        if (currentStatusTopPx > 0) latchedStatusTopPx = currentStatusTopPx
        val defaultHeaderHeightPx = latchedStatusTopPx + with(density) { 65.dp.roundToPx() }
        var measuredHeaderHeightPx by remember { mutableIntStateOf(0) }
        val effectiveHeaderHeightPx = if (measuredHeaderHeightPx > 0) measuredHeaderHeightPx else defaultHeaderHeightPx
        val focusChromeProgress by animateFloatAsState(
            targetValue = if (screenState.isBarsVisible) 1f else 0f,
            animationSpec = tween(280, easing = FastOutSlowInEasing),
            label = "preview_focus_chrome"
        )
        val animatedHeaderOffsetPx = effectiveHeaderHeightPx * focusChromeProgress
        val contentTopPaddingDp = if (!usesTopTranslationOffset) with(density) { animatedHeaderOffsetPx.roundToInt().toDp() } else 0.dp
        val usesReaderGestures = (activeFile?.extension?.lowercase() in setOf("pdf", "docx", "docm", "dotx", "dotm", "doc", "txt", "png", "jpg", "jpeg", "webp", "gif", "bmp") ||
            activeFile?.extension?.lowercase() in com.example.core.format.PptxPreviewPolicy.ALL_PRESENTATION_EXTENSIONS ||
            activeFile?.extension?.lowercase() in EditCopyStorage.MARKDOWN_EXTENSIONS) ||
            fileState is MainViewModel.FileContentState.PdfSuccess ||
            fileState is MainViewModel.FileContentState.DocxSuccess ||
            fileState is MainViewModel.FileContentState.PptxSuccess ||
            fileState is MainViewModel.FileContentState.ImageSuccess
        val isArchivePreview = fileState is MainViewModel.FileContentState.ZipSuccess ||
            fileState is MainViewModel.FileContentState.ArchivePasswordRequired ||
            activeFile?.extension?.lowercase() in setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz", "cbz", "jar", "apk", "aab")
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (!usesReaderGestures) {
                        if (!isArchivePreview && !isEditMode) {
                            Modifier.pointerInput(activeFile?.path) {
                                detectTapGestures(onTap = { screenState.isBarsVisible = !screenState.isBarsVisible })
                            }
                        } else Modifier
                    } else Modifier
                )
                .background(previewCanvasColor)
                .padding(innerPadding)
        ) {
            PreviewContent(
                state = PreviewContentState(
                    fileState = fileState,
                    settings = settings,
                    expandedZipPaths = expandedZipPaths,
                    isDarkTheme = isDarkTheme,
                    isBarsVisible = screenState.isBarsVisible,
                    isHtmlFile = isHtmlFile,
                    isWebRenderActive = isWebRenderActive,
                    htmlScriptsEnabled = htmlScriptsEnabled,
                    isEditMode = isEditMode,
                    editTextValue = screenState.editTextValue,
                    fullPreviewText = screenState.fullPreviewText,
                    isFullTextLoading = isFullTextLoading,
                    largeTextSearchError = screenState.largeTextSearchError,
                    inViewerSearchQuery = inViewerSearchQuery,
                    searchTriggerNext = screenState.searchTriggerNext,
                    searchTriggerPrev = screenState.searchTriggerPrev,
                    viewerSyntaxTheme = screenState.viewerSyntaxTheme,
                    viewerFontSizeSp = screenState.viewerFontSizeSp,
                    viewerZoomPercent = screenState.viewerZoomPercent,
                    pendingScrollRequest = screenState.pendingScrollRequest,
                    pdfViewRotation = screenState.pdfViewRotation,
                    currentMatchIndex = screenState.currentMatchIndex,
                    scrollToPage = screenState.scrollToPage,
                    pageJumpToken = screenState.pageJumpToken,
                    currentPdfPage = screenState.currentPdfPage,
                    totalPdfPages = screenState.totalPdfPages,
                    docxViewerState = docxViewerState,
                    pptxViewerState = pptxViewerState,
                    docxTopOffsetPx = animatedHeaderOffsetPx,
                    pdfTopOffsetPx = animatedHeaderOffsetPx,
                    pptxTopOffsetPx = if (fileState is MainViewModel.FileContentState.PptxSuccess && isSearchInViewerOpen) animatedHeaderOffsetPx else 0f,
                    isSearchInViewerOpen = isSearchInViewerOpen
                ),
                actions = PreviewContentActions(
                    onBack = handleBack,
                    openArchive = { file, password -> viewModel.openFile(file, password) },
                    onEditTextChanged = { newValue ->
                        if (newValue.text != screenState.editTextValue.text) {
                            editUndoStack.push(screenState.editTextValue)
                            editRedoStack.clear()
                        }
                        screenState.editTextValue = newValue
                    },
                    enableHtmlScripts = onEnableHtmlScripts,
                    toggleBars = { screenState.isBarsVisible = !screenState.isBarsVisible },
                    onLargeTextSearchResultCount = { count, index, truncated ->
                        if (!isLargeTextSearchable) {
                            screenState.totalMatchesCount = count
                            screenState.currentMatchIndex = if (count > 0) index.coerceAtLeast(0) else 0
                            screenState.searchResultsTruncated = truncated
                        }
                    },
                    onScrollRequestHandled = { screenState.pendingScrollRequest = null },
                    saveSpreadsheet = { file, rows -> viewModel.saveSpreadsheetFile(file, rows) },
                    toggleZipExpanded = { path -> viewModel.toggleZipPathExpanded(path) },
                    openZipEntry = { file, node, password -> viewModel.openZipEntry(file, node, password) },
                    extractZipEntry = { file, node, password -> viewModel.extractSingleZipEntry(file, node, password) },
                    extractAllArchive = { file, password -> pendingZipExtractAll = file to password },
                    onPdfScrollHandled = { screenState.scrollToPage = null },
                    onPdfScrubJump = { page -> screenState.scrollToPage = page - 1; screenState.pageJumpToken++ },
                    onPdfSearchSnapshot = { snapshot, searching ->
                        screenState.pdfSearchSnapshot = snapshot
                        screenState.totalMatchesCount = snapshot.count
                        screenState.searchResultsTruncated = snapshot.truncated
                        screenState.isPdfSearchLoading = searching
                        screenState.pdfSearchError = null
                        if (!searching) screenState.currentMatchIndex = 0
                    },
                    onPdfSearchError = { message ->
                        screenState.pdfSearchError = message
                        screenState.isPdfSearchLoading = false
                    },
                    onPdfPageChanged = { page, total ->
                        screenState.currentPdfPage = page
                        screenState.totalPdfPages = total
                    },
                    onDocxSearchResultCount = { count, index, truncated ->
                        screenState.totalMatchesCount = count
                        screenState.currentMatchIndex = if (count > 0) index.coerceAtLeast(0) else 0
                        screenState.searchResultsTruncated = truncated
                    },
                    onDocxWebViewCreated = { screenState.docxPreviewWebView = it },
                    onDocxReady = { screenState.docxPreviewReady = true },
                    onDocxRendererFallback = { fallback -> screenState.isDocxRenderFallback = fallback },
                    closePresentation = { viewModel.closeCurrentFile() },
                    openInViewerSearch = { if (!isSearchInViewerOpen) toggleInViewerSearch() },
                    jumpToSlideDialog = { screenState.showJumpDialog = true },
                    printPresentation = { activeFile?.let(launchPptxPrint) },
                    shareCurrentFile = { activeFile?.let { shareFile(context, File(it.path), it.extension) } },
                    openPropertiesDialog = { screenState.showPropertiesDialog = true }
                ),
                modifier = Modifier.fillMaxSize().padding(top = contentTopPaddingDp)
            )

            val isPdf = fileState is MainViewModel.FileContentState.PdfSuccess
            val isDocx = fileState is MainViewModel.FileContentState.DocxSuccess
            val isPptx = fileState is MainViewModel.FileContentState.PptxSuccess
            val isImage = fileState is MainViewModel.FileContentState.ImageSuccess
            val activeExt = activeFile?.extension?.lowercase().orEmpty()
            val isMarkdown = activeExt in EditCopyStorage.MARKDOWN_EXTENSIONS
            val isText = fileState is MainViewModel.FileContentState.TextSuccess ||
                (activeExt in setOf("txt", "md", "markdown", "json", "xml", "html", "htm", "js", "ts", "css", "log", "yaml", "yml", "ini", "conf", "sh", "py", "java", "kt", "c", "cpp", "h", "sql", "csv", "tsv"))

            val showFloatingBar = isPdf || isDocx || isImage || isText

            if (showFloatingBar) {
                val trayKind = when {
                    isPdf -> PreviewTrayKind.PDF
                    isDocx -> PreviewTrayKind.DOCX
                    isImage -> PreviewTrayKind.IMAGE
                    isMarkdown -> PreviewTrayKind.MARKDOWN
                    else -> PreviewTrayKind.TEXT
                }
                val trayTextState = fileState as? MainViewModel.FileContentState.TextSuccess
                PreviewFloatingTray(
                    visible = screenState.isBarsVisible && !pptxViewerState.isSlideshowActive,
                    liftForIme = isEditMode,
                    state = PreviewTrayState(
                        kind = trayKind,
                        isEditMode = isEditMode,
                        isSearchOpen = isSearchInViewerOpen,
                        currentPage = if (isPptx) pptxViewerState.currentSlide else screenState.currentPdfPage,
                        pageCount = if (isPptx) pptxViewerState.totalSlides else screenState.totalPdfPages,
                        hasUnsavedEdits = hasUnsavedEdits,
                        hasUndo = editUndoStack.isNotEmpty,
                        hasRedo = editRedoStack.isNotEmpty,
                        canEdit = trayTextState?.editable == true,
                        isPresentation = isPptx
                    ),
                    modifier = Modifier.align(Alignment.BottomCenter).background(Color.Transparent),
                    onAction = { action ->
                        when (action) {
                            PreviewTrayAction.JUMP_PAGE -> screenState.showJumpDialog = true
                            PreviewTrayAction.ROTATE -> context.findHostActivity()?.let { activity ->
                                activity.requestedOrientation = com.example.core.format.ScreenOrientationPolicy.toggleOrientation(
                                    activity.resources.configuration.orientation
                                )
                            }
                            PreviewTrayAction.FIND -> toggleInViewerSearch()
                            PreviewTrayAction.PRINT -> when {
                                isPptx -> activeFile?.let(launchPptxPrint)
                                trayKind == PreviewTrayKind.PDF -> activeFile?.let(launchPdfPrint)
                                trayKind == PreviewTrayKind.DOCX -> docxViewerState.print()
                                trayKind == PreviewTrayKind.IMAGE -> activeFile?.let { FilePrintHelper.printImage(context, File(it.path), it.name) }
                                else -> activeFile?.let { entity ->
                                    val ext = entity.extension.lowercase()
                                    printScope.launch {
                                        val result = if (trayTextState != null && !trayTextState.truncated) Result.success(trayTextState.content)
                                        else readBoundedPreviewText(File(entity.path), trayTextState?.charsetName ?: "UTF-8")
                                        result.onSuccess { content ->
                                            if (ext in EditCopyStorage.MARKDOWN_EXTENSIONS) FilePrintHelper.printMarkdown(context, content, entity.name)
                                            else FilePrintHelper.printTextOrMarkdown(context, content, entity.name)
                                        }.onFailure { showPreviewTextOperationError(context, it) }
                                    }
                                }
                            }
                            PreviewTrayAction.SHARE -> activeFile?.let { shareFile(context, File(it.path), it.extension) }
                            PreviewTrayAction.EDIT_DOCUMENT -> screenState.showDocxEditComingSoon = true
                            PreviewTrayAction.START_SLIDESHOW -> pptxViewerState.enterSlideshow()
                            PreviewTrayAction.UNDO -> if (editUndoStack.isNotEmpty) editUndoStack.pop()?.let { previous ->
                                editRedoStack.push(screenState.editTextValue)
                                screenState.editTextValue = previous
                            }
                            PreviewTrayAction.REDO -> if (editRedoStack.isNotEmpty) editRedoStack.pop()?.let { next ->
                                editUndoStack.push(screenState.editTextValue)
                                screenState.editTextValue = next
                            }
                            PreviewTrayAction.INDENT -> applyTabIndent(screenState.editTextValue.text, screenState.editTextValue.selection, settings.tabSize)?.let { result ->
                                editUndoStack.push(screenState.editTextValue)
                                editRedoStack.clear()
                                screenState.editTextValue = TextFieldValue(result.text, result.newSelection)
                            }
                            PreviewTrayAction.BOLD -> {
                                editUndoStack.push(screenState.editTextValue)
                                editRedoStack.clear()
                                applyMarkdownWrap(screenState.editTextValue.text, screenState.editTextValue.selection, "**").let { screenState.editTextValue = TextFieldValue(it.text, it.newSelection) }
                            }
                            PreviewTrayAction.ITALIC -> {
                                editUndoStack.push(screenState.editTextValue)
                                editRedoStack.clear()
                                applyMarkdownWrap(screenState.editTextValue.text, screenState.editTextValue.selection, "*").let { screenState.editTextValue = TextFieldValue(it.text, it.newSelection) }
                            }
                            PreviewTrayAction.HISTORY -> screenState.showEditHistoryDialog = true
                            PreviewTrayAction.SAVE -> if (hasUnsavedEdits) screenState.showSaveConfirmDialog = true else viewModel.exitEditMode()
                            PreviewTrayAction.JUMP_LINE -> screenState.showJumpToLineDialog = true
                            PreviewTrayAction.OUTLINE -> screenState.showOutlineBottomSheet = true
                            PreviewTrayAction.COPY -> activeFile?.let { entity ->
                                if (trayTextState != null && !trayTextState.truncated) copyPreviewTextToClipboard(context, entity.name, trayTextState.content)
                                else if (trayTextState != null) printScope.launch {
                                    readBoundedPreviewText(File(entity.path), trayTextState.charsetName)
                                        .onSuccess { copyPreviewTextToClipboard(context, entity.name, it) }
                                        .onFailure { showPreviewTextOperationError(context, it) }
                                }
                            }
                            PreviewTrayAction.ENTER_EDIT -> if (!viewModel.enterEditMode()) {
                                android.widget.Toast.makeText(context, "This file can't be edited here", android.widget.Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                )
            }


            PreviewHeader(

                state = PreviewHeaderState(
                    visible = (!isPptx || isSearchInViewerOpen) && screenState.isBarsVisible && !pptxViewerState.isSlideshowActive,
                    title = fileState.fileOrNull?.name ?: "Preview",
                    searchOpen = isSearchInViewerOpen,
                    query = inViewerSearchQuery,
                    isPdfSearch = fileState is MainViewModel.FileContentState.PdfSuccess,
                    isLargeTextSearchable = isLargeTextSearchable,
                    isPdfSearchLoading = screenState.isPdfSearchLoading,
                    isFullTextLoading = isFullTextLoading,
                    pdfSearchError = screenState.pdfSearchError,
                    largeTextSearchError = screenState.largeTextSearchError,
                    totalMatches = screenState.totalMatchesCount,
                    searchResultsTruncated = screenState.searchResultsTruncated,
                    currentMatchIndex = screenState.currentMatchIndex,
                    pdfPageInfo = screenState.pdfSearchSnapshot.matches.getOrNull(screenState.currentMatchIndex)?.pageNumber?.let { " (p.$it)" }.orEmpty(),
                    navigableMatchCount = when {
                        fileState is MainViewModel.FileContentState.PdfSuccess -> screenState.pdfSearchSnapshot.matches.size
                        isLargeTextSearchable -> screenState.largeTextSearchMatches.size
                        activeFile?.extension?.lowercase() in setOf("docx", "doc") -> minOf(screenState.totalMatchesCount, 5_000)
                        activeFile?.extension?.lowercase() in setOf("txt", "md") -> minOf(screenState.totalMatchesCount, 1_000)
                        else -> screenState.totalMatchesCount
                    },
                    isEditMode = isEditMode
                ),
                actions = PreviewHeaderActions(
                    onNavigation = handleBack,
                    onDiscardEdits = { if (hasUnsavedEdits) screenState.showDiscardEditsDialog = true else viewModel.exitEditMode() },
                    onQueryChange = { value ->
                        onSearchQueryChange(value)
                        screenState.currentMatchIndex = 0
                        screenState.totalMatchesCount = 0
                        screenState.searchResultsTruncated = false
                        screenState.pdfSearchError = null
                        screenState.largeTextSearchMatches = emptyList()
                        screenState.largeTextSearchCompletedQuery = ""
                        screenState.largeTextSearchError = null
                        if (fileState is MainViewModel.FileContentState.PdfSuccess) {
                            screenState.isPdfSearchLoading = value.isNotBlank()
                            screenState.pdfSearchSnapshot = PdfSearchSnapshot()
                        }
                    },
                    onCloseSearch = { closeInViewerSearch() },
                    onClearSearch = {
                        onSearchQueryChange("")
                        screenState.currentMatchIndex = 0
                        screenState.totalMatchesCount = 0
                        screenState.searchResultsTruncated = false
                        screenState.pdfSearchSnapshot = PdfSearchSnapshot()
                        screenState.isPdfSearchLoading = false
                        screenState.pdfSearchError = null
                        screenState.largeTextSearchMatches = emptyList()
                        screenState.largeTextSearchCompletedQuery = ""
                        screenState.largeTextSearchError = null
                    },
                    onKeyboardSearch = { goToNextMatch() },
                    onPrevious = { goToPrevMatch() },
                    onNext = { goToNextMatch() },
                    menu = PreviewOverflowMenuActions(
                        share = { if (!isEditMode) activeFile?.let { shareFile(context, File(it.path), if (fileState is MainViewModel.FileContentState.DocxSuccess) "docx" else it.extension) } },
                        saveChanges = { if (hasUnsavedEdits) screenState.showSaveConfirmDialog = true else viewModel.exitEditMode() },
                        jumpToPage = { screenState.showJumpDialog = true },
                        openSystemViewer = { activeFile?.let { openPdfInBrowser(context, File(it.path)) } },
                        openOutline = { screenState.showOutlineBottomSheet = true },
                        openAppearance = { screenState.showAppearanceBottomSheet = true },
                        goToLine = { screenState.showJumpToLineDialog = true },
                        printOrExport = {
                            activeFile?.let { entity ->
                                val ext = entity.extension.lowercase()
                                when {
                                    ext == "pdf" -> launchPdfPrint(entity)
                                    fileState is MainViewModel.FileContentState.DocxSuccess || fileState is MainViewModel.FileContentState.DocxPreviewLimitExceeded || ext in setOf("docx", "docm", "dotx", "dotm", "doc") -> docxViewerState.print()
                                    fileState is MainViewModel.FileContentState.PptxSuccess || com.example.core.format.PptxPreviewPolicy.isPresentationExtension(ext) -> launchPptxPrint(entity)
                                    ext in setOf("png", "jpg", "jpeg", "webp", "gif") -> FilePrintHelper.printImage(context, File(entity.path), entity.name)
                                    else -> {
                                        val textState = fileState as? MainViewModel.FileContentState.TextSuccess
                                        printScope.launch {
                                            val result = if (textState != null && !textState.truncated) Result.success(textState.content)
                                            else readBoundedPreviewText(File(entity.path), textState?.charsetName ?: "UTF-8")
                                            result.onSuccess { text ->
                                                if (ext in EditCopyStorage.MARKDOWN_EXTENSIONS) FilePrintHelper.printMarkdown(context, text, entity.name)
                                                else FilePrintHelper.printTextOrMarkdown(context, text, entity.name)
                                            }.onFailure { showPreviewTextOperationError(context, it) }
                                        }
                                    }
                                }
                            }
                        },
                        properties = { screenState.showPropertiesDialog = true },
                        removeFromHistory = { activeFile?.let { viewModel.deleteRecentFile(it); handleBack() } },
                        startSlideshow = { pptxViewerState.enterSlideshow() },
                        findInDocument = { toggleInViewerSearch() }
                    )
                ),
                isPdf = fileState is MainViewModel.FileContentState.PdfSuccess,
                isDocx = fileState is MainViewModel.FileContentState.DocxSuccess,
                hasOutline = activeFile?.extension?.lowercase() in EditCopyStorage.MARKDOWN_EXTENSIONS && !isEditMode,
                isTextFile = activeFile?.extension?.lowercase() in setOf("txt", "md", "markdown", "json", "xml", "html", "htm", "js", "ts", "css", "log", "yaml", "yml", "ini", "conf", "sh", "py", "java", "kt", "c", "cpp", "h", "sql", "csv", "tsv"),
                isPrintable = fileState !is MainViewModel.FileContentState.ZipSuccess &&
                    fileState !is MainViewModel.FileContentState.ArchivePasswordRequired &&
                    fileState !is MainViewModel.FileContentState.MediaSuccess &&
                    fileState !is MainViewModel.FileContentState.SqliteSuccess &&
                    fileState !is MainViewModel.FileContentState.FontSuccess &&
                    fileState !is MainViewModel.FileContentState.Model3dSuccess &&
                    activeExt !in setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz", "cbz", "jar", "apk", "aab"),
                useLightChrome = isPdf || isDocx || activeExt in setOf("docx", "docm", "dotx", "dotm", "doc", "pdf"),
                isPresentation = isPptx,
                focusRequester = searchFieldFocusRequester,
                modifier = Modifier.align(Alignment.TopCenter),
                onExpandedHeightPx = { measuredHeaderHeightPx = it }
            )

        }
    }

    PreviewDialogHost(
        state = PreviewDialogState(
            activeFile = activeFile,
            currentDocumentText = (fileState as? MainViewModel.FileContentState.TextSuccess)?.let { screenState.fullPreviewText ?: it.content },
            showProperties = screenState.showPropertiesDialog,
            showDocxEditNotice = screenState.showDocxEditComingSoon,
            showJumpToLine = screenState.showJumpToLineDialog,
            showJumpToPage = screenState.showJumpDialog,
            pendingLink = screenState.pendingLinkToOpen,
            showOutline = screenState.showOutlineBottomSheet,
            showAppearance = screenState.showAppearanceBottomSheet,
            isEditMode = isEditMode,
            showDiscard = screenState.showDiscardEditsDialog,
            showSave = screenState.showSaveConfirmDialog,
            showHistory = screenState.showEditHistoryDialog,
            viewerTheme = screenState.viewerSyntaxTheme,
            viewerFontSizeSp = screenState.viewerFontSizeSp,
            viewerZoomPercent = screenState.viewerZoomPercent,
            draft = screenState.editTextValue,
            history = editUndoStack.snapshot(),
            totalPages = if (fileState is MainViewModel.FileContentState.PptxSuccess) pptxViewerState.totalSlides else screenState.totalPdfPages
        ),
        actions = PreviewDialogActions(
            dismissProperties = { screenState.showPropertiesDialog = false },
            dismissDocxEditNotice = { screenState.showDocxEditComingSoon = false },
            dismissJumpToLine = { screenState.showJumpToLineDialog = false },
            goToLine = { line ->
                val ext = activeFile?.extension?.lowercase().orEmpty()
                val content = (fileState as? MainViewModel.FileContentState.TextSuccess)?.let { screenState.fullPreviewText ?: it.content }.orEmpty()
                val headingIndex = if (ext in EditCopyStorage.MARKDOWN_EXTENSIONS) {
                    DocumentOutlineParser.parseHeadings(content).indexOfFirst { it.lineNumber == line }.takeIf { it >= 0 }
                } else null
                screenState.pendingScrollRequest = ViewerScrollRequest(lineNumber = line, headingIndex = headingIndex)
            },
            dismissJumpToPage = { screenState.showJumpDialog = false },
            goToPage = { page ->
                if (fileState is MainViewModel.FileContentState.DocxSuccess) docxViewerState.goToPage(page)
                if (fileState is MainViewModel.FileContentState.PptxSuccess) pptxViewerState.goToSlide(page)
                screenState.scrollToPage = page - 1
                screenState.pageJumpToken++
            },
            dismissLink = { screenState.pendingLinkToOpen = null },
            dismissOutline = { screenState.showOutlineBottomSheet = false },
            dismissAppearance = { screenState.showAppearanceBottomSheet = false },
            selectOutlineLine = { line ->
                val content = (fileState as? MainViewModel.FileContentState.TextSuccess)?.let { screenState.fullPreviewText ?: it.content }.orEmpty()
                val markdown = activeFile?.extension?.lowercase() in EditCopyStorage.MARKDOWN_EXTENSIONS
                val headingIndex = if (markdown) DocumentOutlineParser.parseHeadings(content).indexOfFirst { it.lineNumber == line }.takeIf { it >= 0 } else null
                screenState.pendingScrollRequest = ViewerScrollRequest(lineNumber = line, headingIndex = headingIndex)
            },
            themeChanged = { screenState.viewerSyntaxTheme = it },
            fontSizeChanged = { screenState.viewerFontSizeSp = it },
            zoomChanged = { screenState.viewerZoomPercent = it },
            dismissDiscard = { screenState.showDiscardEditsDialog = false },
            exitEditMode = { screenState.showDiscardEditsDialog = false; viewModel.exitEditMode() },
            dismissSave = { screenState.showSaveConfirmDialog = false },
            saveDraft = {
                screenState.showSaveConfirmDialog = false
                activeFile?.let {
                    viewModel.saveTextFile(it, screenState.editTextValue.text, exitEditOnSave = true)
                    screenState.editOriginalContent = screenState.editTextValue.text
                }
            },
            dismissHistory = { screenState.showEditHistoryDialog = false },
            restoreHistory = { restored ->
                editUndoStack.push(screenState.editTextValue)
                editRedoStack.clear()
                screenState.editTextValue = restored
            }
        )
    )

    pendingZipExtractAll?.let { (archiveEntity, archivePwd) ->
        val repo = viewModel.fileManagerSession.repository
        val archiveFile = remember(archiveEntity.path) { File(archiveEntity.path) }
        val parentDir = remember(archiveEntity.path) {
            ArchiveActionHelper.resolveArchiveExtractParentDir(
                archiveFile = archiveFile,
                downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                appCacheDir = context.cacheDir,
                appFilesDir = context.filesDir
            )
        }
        val extraRoots = remember(parentDir.absolutePath) {
            if (parentDir.exists() && parentDir.isDirectory) {
                listOf("Parent folder" to parentDir)
            } else {
                emptyList()
            }
        }
        com.example.ui.filemanager.FolderDestinationPickerDialog(
            action = com.example.ui.filemanager.PendingFolderAction.Extract(listOf(archiveFile)),
            repository = repo,
            onDismiss = { pendingZipExtractAll = null },
            onSelectDestination = { chosenDir ->
                pendingZipExtractAll = null
                runExtractInBackground = false
                viewModel.extractAllArchive(archiveEntity, archivePwd, chosenDir)
            },
            initialDirOverride = parentDir,
            extraQuickRoots = extraRoots
        )
    }

    extractProgress?.takeIf { !runExtractInBackground }?.let { progress ->
        com.example.ui.filemanager.ArchiveExtractionProgressDialog(
            archiveName = progress.archiveName,
            progress = progress.toFileOperationProgress(),
            onRunInBackground = { runExtractInBackground = true },
            onCancel = {
                runExtractInBackground = false
                viewModel.cancelArchiveExtraction()
            }
        )
    }

    pendingPrintAuthPdf?.let { lockedPdf ->
        AlertDialog(
            onDismissRequest = {
                if (!isVerifyingPrintPassword) {
                    pendingPrintAuthPdf = null
                }
            },
            modifier = Modifier.testTag("pdf_print_password_dialog"),
            title = { Text("Password Required to Print") },
            text = {
                Column {
                    Text(
                        text = "Enter the password for ${lockedPdf.name} before printing.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = printPasswordInput,
                        onValueChange = {
                            printPasswordInput = it
                            printPasswordError = null
                        },
                        enabled = !isVerifyingPrintPassword,
                        singleLine = true,
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        isError = printPasswordError != null,
                        label = { Text("Password") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("pdf_print_password_input")
                    )
                    if (printPasswordError != null) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = printPasswordError.orEmpty(),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.testTag("pdf_print_password_error")
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !isVerifyingPrintPassword && printPasswordInput.isNotEmpty(),
                    onClick = {
                        val targetFile = File(lockedPdf.path)
                        val candidatePassword = printPasswordInput
                        isVerifyingPrintPassword = true
                        printPasswordError = null
                        verifyPdfPasswordWithPdfJs(context, targetFile, candidatePassword) { ok, message ->
                            isVerifyingPrintPassword = false
                            if (ok) {
                                PdfPrintAuthPolicy.markUnlocked(targetFile, candidatePassword)
                                pendingPrintAuthPdf = null
                                startFlattenAndPrint(lockedPdf, candidatePassword)
                            } else {
                                printPasswordError = message ?: "Incorrect password"
                            }
                        }
                    },
                    modifier = Modifier.testTag("pdf_print_password_submit")
                ) {
                    if (isVerifyingPrintPassword) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Text("Print")
                    }
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isVerifyingPrintPassword,
                    onClick = { pendingPrintAuthPdf = null },
                    modifier = Modifier.testTag("pdf_print_password_cancel")
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    if (isPreparingPrint) {
        val (currentPage, totalPages) = flattenProgress ?: (0 to 0)
        val cancelFlatten: () -> Unit = {
            activeFlattenHandle?.cancel()
            activeFlattenHandle = null
            isPreparingPrint = false
            flattenProgress = null
            PdfPrintFlattenPolicy.cleanupTempPrintFile(activeFlattenedPrintFile)
            activeFlattenedPrintFile = null
        }
        AlertDialog(
            onDismissRequest = cancelFlatten,
            modifier = Modifier.testTag("pdf_flatten_progress"),
            title = { Text("Preparing secure print") },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = if (totalPages > 0 && currentPage > 0) {
                            "Preparing secure print — page $currentPage of $totalPages"
                        } else {
                            "Preparing secure print…"
                        },
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    if (totalPages > 0 && currentPage > 0) {
                        LinearProgressIndicator(
                            progress = { (currentPage.toFloat() / totalPages.toFloat()).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(
                    onClick = cancelFlatten,
                    modifier = Modifier.testTag("pdf_flatten_progress_cancel")
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    if (isPreparingPptxPrint) {
        val (currentSlide, totalSlides) = pptxPrintProgress ?: (0 to 0)
        val cancelPptxPrint: () -> Unit = {
            activePptxPrintHandle?.cancel()
            activePptxPrintHandle = null
            isPreparingPptxPrint = false
            pptxPrintProgress = null
            PptxPrintPolicy.cleanupTempPrintFile(activePptxPrintFile)
            activePptxPrintFile = null
        }
        AlertDialog(
            onDismissRequest = cancelPptxPrint,
            modifier = Modifier.testTag("pptx_flatten_progress"),
            title = { Text("Preparing print") },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = PptxPrintPolicy.formatProgressText(currentSlide, totalSlides),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    if (totalSlides > 0 && currentSlide > 0) {
                        LinearProgressIndicator(
                            progress = { (currentSlide.toFloat() / totalSlides.toFloat()).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(
                    onClick = cancelPptxPrint,
                    modifier = Modifier.testTag("pptx_flatten_progress_cancel")
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}
