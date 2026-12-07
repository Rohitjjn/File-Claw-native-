package com.example.ui.preview.chrome

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.automirrored.outlined.FormatIndentIncrease
import androidx.compose.material.icons.automirrored.outlined.RotateRight
import androidx.compose.material.icons.automirrored.outlined.Toc
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FormatBold
import androidx.compose.material.icons.filled.FormatItalic
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FormatLineSpacing
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The preview route that determines the compact action set. */
enum class PreviewTrayKind { PDF, DOCX, IMAGE, MARKDOWN, TEXT }
enum class PreviewTrayAction {
    JUMP_PAGE, ROTATE, FIND, PRINT, SHARE, EDIT_DOCUMENT, START_SLIDESHOW,
    UNDO, REDO, INDENT, BOLD, ITALIC, HISTORY, SAVE, JUMP_LINE, OUTLINE, COPY, ENTER_EDIT
}

data class PreviewTrayState(
    val kind: PreviewTrayKind,
    val isEditMode: Boolean,
    val isSearchOpen: Boolean,
    val currentPage: Int = 1,
    val pageCount: Int = 1,
    val hasUnsavedEdits: Boolean = false,
    val hasUndo: Boolean = false,
    val hasRedo: Boolean = false,
    val canEdit: Boolean = false,
    val isPresentation: Boolean = false
)

/** Transparent floating sibling overlay; visual controls are independent of coordinator state. */
@Composable
fun PreviewFloatingTray(
    visible: Boolean,
    liftForIme: Boolean,
    state: PreviewTrayState,
    onAction: (PreviewTrayAction) -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val navBottomPx = WindowInsets.navigationBars.getBottom(density)
    var latchedNavBottomPx by remember { mutableIntStateOf(navBottomPx) }
    if (navBottomPx > 0) latchedNavBottomPx = navBottomPx
    val navBottomDp = with(density) { latchedNavBottomPx.toDp() }

    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(tween(280, easing = FastOutSlowInEasing)) { it } + fadeIn(tween(280, easing = FastOutSlowInEasing)),
        exit = slideOutVertically(tween(280, easing = FastOutSlowInEasing)) { it } + fadeOut(tween(280, easing = FastOutSlowInEasing)),
        modifier = modifier
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().then(
                if (liftForIme) Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                else Modifier.padding(bottom = navBottomDp)
            ).padding(bottom = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(32.dp),
                color = Color.White.copy(alpha = 0.96f),
                border = BorderStroke(1.dp, Color.Black.copy(alpha = 0.12f)),
                shadowElevation = 8.dp,
                modifier = Modifier.padding(horizontal = 16.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    if (state.isPresentation) {
                        PagePill(state, onAction)
                        TrayIcon(Icons.AutoMirrored.Outlined.RotateRight, "Switch portrait/landscape", PreviewTrayAction.ROTATE, onAction)
                        TrayIcon(Icons.Outlined.Print, "Print presentation", PreviewTrayAction.PRINT, onAction)
                        TrayIcon(Icons.Default.Edit, "Edit", PreviewTrayAction.EDIT_DOCUMENT, onAction)
                        ClaudeSquarePlayButton(
                            onClick = { onAction(PreviewTrayAction.START_SLIDESHOW) },
                            testTag = "tray_slideshow_play_button"
                        )
                    } else when (state.kind) {
                        PreviewTrayKind.PDF -> {
                            PagePill(state, onAction)
                            TrayIcon(Icons.AutoMirrored.Outlined.RotateRight, "Switch portrait/landscape", PreviewTrayAction.ROTATE, onAction)
                            TrayIcon(Icons.Outlined.Search, "Find in document", PreviewTrayAction.FIND, onAction, state.isSearchOpen)
                            TrayIcon(Icons.Outlined.Print, "Print or Save as PDF", PreviewTrayAction.PRINT, onAction)
                            TrayIcon(Icons.Outlined.Share, "Share PDF", PreviewTrayAction.SHARE, onAction)
                        }
                        PreviewTrayKind.DOCX -> {
                            PagePill(state, onAction)
                            TrayIcon(Icons.AutoMirrored.Outlined.RotateRight, "Switch portrait/landscape", PreviewTrayAction.ROTATE, onAction)
                            TrayIcon(Icons.Outlined.Search, "Find in document", PreviewTrayAction.FIND, onAction, state.isSearchOpen)
                            TrayIcon(Icons.Outlined.Print, "Print document", PreviewTrayAction.PRINT, onAction)
                            TrayIcon(Icons.Default.Edit, "Edit", PreviewTrayAction.EDIT_DOCUMENT, onAction)
                        }
                        PreviewTrayKind.IMAGE -> {
                            Surface(shape = RoundedCornerShape(18.dp), color = Color.White) {
                                Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Outlined.Image, null, modifier = Modifier.size(16.dp), tint = Color.Black)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Photo Viewer", fontSize = 12.sp, color = Color.Black)
                                }
                            }
                            TrayIcon(Icons.Outlined.Print, "Print photo", PreviewTrayAction.PRINT, onAction)
                            TrayIcon(Icons.Outlined.Share, "Share image", PreviewTrayAction.SHARE, onAction)
                        }
                        PreviewTrayKind.MARKDOWN, PreviewTrayKind.TEXT -> if (state.isEditMode) {
                            TrayIcon(Icons.AutoMirrored.Filled.Undo, "Undo", PreviewTrayAction.UNDO, onAction, enabled = state.hasUndo)
                            TrayIcon(Icons.AutoMirrored.Filled.Redo, "Redo", PreviewTrayAction.REDO, onAction, enabled = state.hasRedo)
                            TrayIcon(Icons.AutoMirrored.Outlined.FormatIndentIncrease, "Indent", PreviewTrayAction.INDENT, onAction)
                            if (state.kind == PreviewTrayKind.MARKDOWN) {
                                TrayIcon(Icons.Default.FormatBold, "Bold", PreviewTrayAction.BOLD, onAction)
                                TrayIcon(Icons.Default.FormatItalic, "Italic", PreviewTrayAction.ITALIC, onAction)
                            }
                            TrayIcon(Icons.Default.History, "Edit history", PreviewTrayAction.HISTORY, onAction, enabled = state.hasUndo)
                            ClaudeActionPill(
                                icon = Icons.Default.Save,
                                label = "Save",
                                action = PreviewTrayAction.SAVE,
                                onAction = onAction,
                                testTag = "tray_save_button"
                            )
                        } else {
                            TrayIcon(Icons.Outlined.Search, "Find in document", PreviewTrayAction.FIND, onAction, state.isSearchOpen)
                            if (state.kind == PreviewTrayKind.MARKDOWN) {
                                TrayIcon(Icons.AutoMirrored.Outlined.Toc, "Document outline", PreviewTrayAction.OUTLINE, onAction)
                            } else {
                                TrayIcon(Icons.Outlined.FormatLineSpacing, "Jump to line", PreviewTrayAction.JUMP_LINE, onAction)
                            }
                            TrayIcon(Icons.Outlined.Print, "Print or export as PDF", PreviewTrayAction.PRINT, onAction)
                            TrayIcon(Icons.Outlined.ContentCopy, "Copy all text", PreviewTrayAction.COPY, onAction)
                            if (state.canEdit) {
                                ClaudeActionPill(
                                    icon = Icons.Default.Edit,
                                    label = "Edit",
                                    action = PreviewTrayAction.ENTER_EDIT,
                                    onAction = onAction,
                                    testTag = "tray_edit_button"
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ClaudeActionPill(
    icon: ImageVector,
    label: String,
    action: PreviewTrayAction,
    onAction: (PreviewTrayAction) -> Unit,
    testTag: String
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .testTag(testTag)
            .clickable { onAction(action) }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(4.dp))
            Text(
                text = label,
                color = MaterialTheme.colorScheme.onPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
private fun PagePill(state: PreviewTrayState, onAction: (PreviewTrayAction) -> Unit) {
    Surface(
        shape = RoundedCornerShape(18.dp), color = Color.White,
        modifier = Modifier.clickable { onAction(PreviewTrayAction.JUMP_PAGE) }
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
            Icon(Icons.Outlined.Description, "Page indicator", modifier = Modifier.size(16.dp), tint = Color.Black)
            Spacer(Modifier.width(6.dp))
            Text("${state.currentPage} / ${if (state.kind == PreviewTrayKind.DOCX) "≈" else ""}${state.pageCount.coerceAtLeast(1)}", fontSize = 12.sp, color = Color.Black)
        }
    }
}

@Composable
private fun ClaudeSquarePlayButton(
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .height(36.dp)
            .widthIn(min = 64.dp)
            .testTag(testTag)
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 14.dp)) {
            Text(
                text = "Play",
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun TrayIcon(
    icon: ImageVector,
    description: String,
    action: PreviewTrayAction,
    onAction: (PreviewTrayAction) -> Unit,
    selected: Boolean = false,
    enabled: Boolean = true
) {
    IconButton(onClick = { onAction(action) }, enabled = enabled, modifier = Modifier.size(36.dp)) {
        Icon(icon, description, modifier = Modifier.size(18.dp), tint = if (selected) MaterialTheme.colorScheme.primary else Color.Black)
    }
}
