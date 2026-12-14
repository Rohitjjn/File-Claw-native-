package com.example.ui.preview.viewers

import android.content.Context
import android.net.Uri
import android.os.Environment
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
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
import com.example.utils.FilePrintHelper
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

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
    var pendingTreeExtractTarget by remember { mutableStateOf<Pair<RecentFileEntity, String>?>(null) }
    val extractProgress by viewModel.archiveExtractProgress.collectAsState()
    val extractFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri: Uri? ->
        val target = pendingTreeExtractTarget
        pendingTreeExtractTarget = null
        if (treeUri != null && target != null) {
            viewModel.fileManagerSession.repository.permissionManager.persistTreePermission(treeUri)
            viewModel.extractAllArchiveToTree(target.first, target.second, treeUri)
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
            fileState is MainViewModel.FileContentState.PptxSuccess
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
                    pptxTopOffsetPx = animatedHeaderOffsetPx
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
                    closePresentation = { viewModel.closeCurrentFile() }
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

            val showFloatingBar = isPdf || isDocx || isPptx || isImage || isText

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
                                isPptx -> activeFile?.let { FilePrintHelper.printPresentation(context, File(it.path), it.name) }
                                trayKind == PreviewTrayKind.PDF -> activeFile?.let { FilePrintHelper.printPdf(context, File(it.path), it.name) }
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
                    visible = screenState.isBarsVisible && !pptxViewerState.isSlideshowActive,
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
                                    ext == "pdf" -> FilePrintHelper.printPdf(context, File(entity.path), entity.name)
                                    fileState is MainViewModel.FileContentState.DocxSuccess || fileState is MainViewModel.FileContentState.DocxPreviewLimitExceeded || ext in setOf("docx", "docm", "dotx", "dotm", "doc") -> docxViewerState.print()
                                    fileState is MainViewModel.FileContentState.PptxSuccess || com.example.core.format.PptxPreviewPolicy.isPresentationExtension(ext) -> FilePrintHelper.printPresentation(context, File(entity.path), entity.name)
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
        val parentDir = remember(archiveEntity.path) {
            ArchiveActionHelper.resolveArchiveExtractParentDir(
                archiveFile = File(archiveEntity.path),
                downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                appCacheDir = context.cacheDir,
                appFilesDir = context.filesDir
            )
        }
        var selectedChoice by remember(archiveEntity.path) {
            mutableStateOf(repo.loadLastExtractAllChoice())
        }
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { pendingZipExtractAll = null },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
            modifier = Modifier.testTag("zip_extract_destination_sheet")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 22.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Extract all",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Choose where to extract ${archiveEntity.name}",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.68f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                val parentSelected = selectedChoice == ArchiveActionHelper.ExtractAllChoice.PARENT_FOLDER
                Surface(
                    onClick = { selectedChoice = ArchiveActionHelper.ExtractAllChoice.PARENT_FOLDER },
                    shape = RoundedCornerShape(14.dp),
                    color = if (parentSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    border = BorderStroke(
                        if (parentSelected) 1.5.dp else 1.dp,
                        if (parentSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("zip_extract_opt_parent")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = parentSelected,
                            onClick = { selectedChoice = ArchiveActionHelper.ExtractAllChoice.PARENT_FOLDER }
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Icon(
                            imageVector = Icons.Outlined.FolderOpen,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Extract to parent folder",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = ArchiveActionHelper.resolveExtractAllDestinationLabel(
                                    ArchiveActionHelper.ExtractAllChoice.PARENT_FOLDER,
                                    parentDir
                                ),
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.64f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                val folderSelected = selectedChoice == ArchiveActionHelper.ExtractAllChoice.SELECT_FOLDER
                Surface(
                    onClick = { selectedChoice = ArchiveActionHelper.ExtractAllChoice.SELECT_FOLDER },
                    shape = RoundedCornerShape(14.dp),
                    color = if (folderSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    border = BorderStroke(
                        if (folderSelected) 1.5.dp else 1.dp,
                        if (folderSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("zip_extract_opt_select_folder")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = folderSelected,
                            onClick = { selectedChoice = ArchiveActionHelper.ExtractAllChoice.SELECT_FOLDER }
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Icon(
                            imageVector = Icons.Outlined.CreateNewFolder,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Select folder",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = ArchiveActionHelper.resolveExtractAllDestinationLabel(
                                    ArchiveActionHelper.ExtractAllChoice.SELECT_FOLDER,
                                    parentDir
                                ),
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.64f)
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = { pendingZipExtractAll = null },
                        modifier = Modifier.testTag("zip_extract_sheet_cancel")
                    ) {
                        Text("Cancel")
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = {
                            repo.saveLastExtractAllChoice(selectedChoice)
                            pendingZipExtractAll = null
                            if (selectedChoice == ArchiveActionHelper.ExtractAllChoice.PARENT_FOLDER) {
                                viewModel.extractAllArchive(archiveEntity, archivePwd)
                            } else {
                                pendingTreeExtractTarget = archiveEntity to archivePwd
                                extractFolderLauncher.launch(null)
                            }
                        },
                        modifier = Modifier.testTag("zip_extract_sheet_confirm")
                    ) {
                        Text("Extract")
                    }
                }
            }
        }
    }

    extractProgress?.let { progress ->
        Dialog(onDismissRequest = {}) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 4.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("zip_extract_progress_dialog")
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Extracting archive…",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = progress.currentEntry.ifBlank { progress.archiveName },
                        fontSize = 12.5.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val fraction = if (progress.totalBytes > 0L) {
                        (progress.bytesExtracted.toFloat() / progress.totalBytes.toFloat()).coerceIn(0f, 1f)
                    } else null
                    if (fraction != null) {
                        LinearProgressIndicator(
                            progress = { fraction },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    if (progress.totalEntries > 0) {
                        Text(
                            text = "${progress.processedEntries} / ${progress.totalEntries} files",
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.62f)
                        )
                    }
                }
            }
        }
    }
}
