package com.example.ui.filemanager

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.RestoreFromTrash
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.VideoFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.ui.component.ClaudeWhiteDropdownMenu
import androidx.core.content.FileProvider
import com.example.R
import com.example.core.filemanager.FileManagerRepository
import com.example.data.RecentFileEntity
import com.example.data.filemanager.StorageVolumeInfo
import com.example.domain.filemanager.ConflictPolicy
import com.example.domain.filemanager.FileOperationProgress
import com.example.domain.filemanager.FileOperationType
import com.example.ui.component.FileTypeIconPaletteRegistry
import com.example.ui.component.MediaThumbnailOrIcon
import com.example.ui.component.RealisticFileIcon
import com.example.ui.component.formatFileSize
import com.example.ui.theme.ClaudeDarkBorder
import com.example.ui.theme.ClaudeDarkSurface
import com.example.ui.theme.ClaudeDarkText
import com.example.ui.theme.ClaudeOnyx
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

sealed interface PendingFolderAction {
    data class Copy(val files: List<File>) : PendingFolderAction
    data class Move(val files: List<File>) : PendingFolderAction
    data class Compress(val files: List<File>) : PendingFolderAction
    data class Extract(val files: List<File>) : PendingFolderAction
}

fun File.toRecentFileEntity(): RecentFileEntity = RecentFileEntity(
    name = name,
    path = absolutePath,
    extension = if (isDirectory) "" else extension.lowercase(),
    size = length(),
    lastOpened = lastModified().takeIf { it > 0L } ?: System.currentTimeMillis()
)

fun MediaEntry.toRecentFileEntity(): RecentFileEntity = RecentFileEntity(
    name = name,
    path = path,
    extension = extension.lowercase(),
    size = size,
    lastOpened = dateModified.takeIf { it > 0L } ?: System.currentTimeMillis(),
    sourceUri = contentUri
)

fun formatMediaDuration(durationMs: Long): String {
    if (durationMs <= 0L) return "0:00"
    val totalSecs = durationMs / 1000L
    val hours = totalSecs / 3600L
    val mins = (totalSecs % 3600L) / 60L
    val secs = totalSecs % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, mins, secs)
    } else {
        String.format(Locale.US, "%d:%02d", mins, secs)
    }
}

fun formatShortDate(timeMs: Long): String {
    if (timeMs <= 0L) return ""
    val sdf = SimpleDateFormat("MMM d, yyyy", Locale.getDefault())
    return sdf.format(Date(timeMs))
}

fun shareFileItem(context: Context, file: File) {
    shareMultipleFiles(context, listOf(file))
}

fun openFileWithSystem(context: Context, file: File) {
    if (!file.exists() || !file.isFile) {
        Toast.makeText(context, "Select a single file to open with another app", Toast.LENGTH_SHORT).show()
        return
    }
    runCatching {
        val uri: Uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val ext = file.extension.lowercase()
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val chooser = Intent.createChooser(viewIntent, "Open ${file.name} with").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }.onFailure {
        Toast.makeText(context, "No compatible app found for ${file.name}", Toast.LENGTH_SHORT).show()
    }
}

fun shareMultipleFiles(context: Context, files: List<File>) {
    val validFiles = files.filter { it.exists() && it.isFile }
    if (validFiles.isEmpty()) {
        Toast.makeText(context, "Select individual files to share", Toast.LENGTH_SHORT).show()
        return
    }
    if (validFiles.size == 1) {
        val file = validFiles.first()
        runCatching {
            val uri: Uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val ext = file.extension.lowercase()
            val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "Share ${file.name}"))
        }.onFailure {
            Toast.makeText(context, "Unable to share ${file.name}", Toast.LENGTH_SHORT).show()
        }
    } else {
        runCatching {
            val uris = ArrayList<Uri>(validFiles.size)
            for (f in validFiles) {
                uris.add(FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f))
            }
            val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "*/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "Share ${validFiles.size} files"))
        }.onFailure {
            Toast.makeText(context, "Unable to share selected files", Toast.LENGTH_SHORT).show()
        }
    }
}

@Composable
fun FileManagerBatchActionBar(
    selectedFiles: List<File>,
    inTrash: Boolean,
    inSafe: Boolean,
    onShare: () -> Unit,
    onTag: () -> Unit,
    onCopy: () -> Unit,
    onMove: () -> Unit,
    onRename: () -> Unit,
    onCompress: () -> Unit,
    onExtractHere: () -> Unit = {},
    onExtractTo: () -> Unit = {},
    onOpenWith: () -> Unit,
    onProperties: () -> Unit,
    onRestore: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val selectedCount = selectedFiles.size
    val canShare = selectedFiles.any { it.isFile }
    val hasProtectedFolder = remember(selectedFiles) {
        selectedFiles.any { com.example.core.security.PathGuard.isProtectedFolder(it) }
    }
    val hasRestrictedAndroid = remember(selectedFiles) {
        selectedFiles.any { com.example.core.security.PathGuard.isRestrictedAndroidSubtree(it) ||
            com.example.core.security.PathGuard.isVolumeRootPath(it.absolutePath) ||
            com.example.core.security.PathGuard.isSystemJunkFolderName(it.name)
        }
    }
    val menuPolicy = remember(selectedFiles) { computeSelectionMoreMenuPolicy(selectedFiles) }
    var moreExpanded by remember { mutableStateOf(false) }

    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val activeTint = if (isDark) ClaudeDarkText else Color(0xFF1C1B1F)
    val mutedTint = activeTint.copy(alpha = 0.35f)
    val barBg = if (isDark) ClaudeDarkSurface else Color.White
    val barDivider = if (isDark) ClaudeDarkBorder else Color(0xFFE6E4DF)

    Surface(
        color = barBg,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        shape = RectangleShape,
        modifier = modifier
            .fillMaxWidth()
            .testTag("fm_batch_action_bar")
    ) {
        Column(
            modifier = Modifier.fillMaxWidth()
        ) {
            HorizontalDivider(
                thickness = 1.dp,
                color = barDivider
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (inTrash || inSafe) {
                    BatchActionButton(
                        icon = Icons.Outlined.RestoreFromTrash,
                        label = "Restore",
                        tooltipText = if (inSafe) "Decrypt and restore selected items" else "Restore selected items",
                        tint = activeTint,
                        testTag = "fm_batch_restore",
                        onClick = onRestore
                    )
                    BatchActionButton(
                        icon = Icons.Outlined.DeleteOutline,
                        label = "Delete",
                        tooltipText = "Permanently delete selected items",
                        tint = Color(0xFFC62828),
                        testTag = "fm_batch_delete",
                        onClick = onDelete
                    )
                    if (selectedCount == 1) {
                        BatchActionButton(
                            icon = Icons.Outlined.Info,
                            label = "Properties",
                            tooltipText = "Inspect file size, path & details",
                            tint = activeTint,
                            testTag = "fm_batch_properties",
                            onClick = onProperties
                        )
                    }
                } else {
                    BatchActionButton(
                        icon = Icons.Outlined.Share,
                        label = "Share",
                        tooltipText = if (canShare) "Share selected files" else "Select files to share",
                        tint = if (canShare) activeTint else mutedTint,
                        testTag = "fm_batch_share",
                        enabled = canShare,
                        onClick = onShare
                    )
                    BatchActionButton(
                        icon = Icons.AutoMirrored.Outlined.Label,
                        label = "Tag",
                        tooltipText = "Assign tags (Important, Work, Study)",
                        tint = activeTint,
                        testTag = "fm_batch_tag",
                        onClick = onTag
                    )
                    val canMove = !hasProtectedFolder
                    BatchActionButton(
                        icon = Icons.AutoMirrored.Outlined.DriveFileMove,
                        label = "Move",
                        tooltipText = if (canMove) "Move selection to another folder" else "Protected system folder can't be moved",
                        tint = if (canMove) activeTint else mutedTint,
                        testTag = "fm_batch_move",
                        enabled = canMove,
                        onClick = onMove
                    )
                    val canDelete = !hasProtectedFolder
                    BatchActionButton(
                        icon = Icons.Outlined.DeleteOutline,
                        label = "Delete",
                        tooltipText = if (canDelete) "Move selection to Trash or delete" else "Protected system folder can't be deleted",
                        tint = if (canDelete) activeTint else mutedTint,
                        testTag = "fm_batch_delete",
                        enabled = canDelete,
                        onClick = onDelete
                    )
                    Box {
                        BatchActionButton(
                            icon = Icons.Default.MoreVert,
                            label = "More",
                            tooltipText = "Copy, rename, compress, open with & info",
                            tint = activeTint,
                            testTag = "fm_batch_more",
                            onClick = { moreExpanded = true }
                        )
                        ClaudeWhiteDropdownMenu(
                            expanded = moreExpanded,
                            onDismissRequest = { moreExpanded = false }
                        ) {
                            val menuTint = MaterialTheme.colorScheme.onSurface
                            if (menuPolicy.showOpenWith) {
                                DropdownMenuItem(
                                    text = { Text("Open with", color = menuTint, fontWeight = FontWeight.Medium) },
                                    leadingIcon = {
                                        Icon(
                                            Icons.AutoMirrored.Outlined.OpenInNew,
                                            contentDescription = null,
                                            tint = menuTint,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    },
                                    onClick = {
                                        moreExpanded = false
                                        onOpenWith()
                                    }
                                )
                            }
                            if (menuPolicy.showCopy) {
                                val canCopy = !hasRestrictedAndroid
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = if (canCopy) "Copy" else "Copy (protected)",
                                            color = if (canCopy) menuTint else menuTint.copy(alpha = 0.4f),
                                            fontWeight = FontWeight.Medium
                                        )
                                    },
                                    enabled = canCopy,
                                    leadingIcon = {
                                        Icon(
                                            Icons.Outlined.ContentCopy,
                                            contentDescription = null,
                                            tint = if (canCopy) menuTint else menuTint.copy(alpha = 0.4f),
                                            modifier = Modifier.size(20.dp)
                                        )
                                    },
                                    onClick = {
                                        moreExpanded = false
                                        onCopy()
                                    }
                                )
                            }
                            if (menuPolicy.showRename) {
                                val canRename = !hasProtectedFolder
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = if (canRename) "Rename" else "Rename (protected)",
                                            color = if (canRename) menuTint else menuTint.copy(alpha = 0.4f),
                                            fontWeight = FontWeight.Medium
                                        )
                                    },
                                    enabled = canRename,
                                    leadingIcon = {
                                        Icon(
                                            Icons.Outlined.DriveFileRenameOutline,
                                            contentDescription = null,
                                            tint = if (canRename) menuTint else menuTint.copy(alpha = 0.4f),
                                            modifier = Modifier.size(20.dp)
                                        )
                                    },
                                    onClick = {
                                        moreExpanded = false
                                        onRename()
                                    }
                                )
                            }
                            if (menuPolicy.showExtractHere) {
                                DropdownMenuItem(
                                    text = { Text("Extract here", color = menuTint, fontWeight = FontWeight.Medium) },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Outlined.FolderZip,
                                            contentDescription = null,
                                            tint = menuTint,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    },
                                    onClick = {
                                        moreExpanded = false
                                        onExtractHere()
                                    }
                                )
                            }
                            if (menuPolicy.showExtractTo) {
                                DropdownMenuItem(
                                    text = { Text("Extract to…", color = menuTint, fontWeight = FontWeight.Medium) },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Outlined.FolderOpen,
                                            contentDescription = null,
                                            tint = menuTint,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    },
                                    onClick = {
                                        moreExpanded = false
                                        onExtractTo()
                                    }
                                )
                            }
                            if (menuPolicy.showCompress) {
                                val canCompress = !hasProtectedFolder
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = if (canCompress) "Compress" else "Compress (protected)",
                                            color = if (canCompress) menuTint else menuTint.copy(alpha = 0.4f),
                                            fontWeight = FontWeight.Medium
                                        )
                                    },
                                    enabled = canCompress,
                                    leadingIcon = {
                                        Icon(
                                            Icons.Outlined.Archive,
                                            contentDescription = null,
                                            tint = if (canCompress) menuTint else menuTint.copy(alpha = 0.4f),
                                            modifier = Modifier.size(20.dp)
                                        )
                                    },
                                    onClick = {
                                        moreExpanded = false
                                        onCompress()
                                    }
                                )
                            }
                            if (menuPolicy.showProperties) {
                                DropdownMenuItem(
                                    text = { Text("Properties", color = menuTint, fontWeight = FontWeight.Medium) },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Outlined.Info,
                                            contentDescription = null,
                                            tint = menuTint,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    },
                                    onClick = {
                                        moreExpanded = false
                                        onProperties()
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BatchActionButton(
    icon: ImageVector,
    label: String,
    tooltipText: String,
    tint: Color,
    testTag: String,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val tooltipState = rememberTooltipState()
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = {
            PlainTooltip(
                containerColor = if (isDark) Color(0xFFF3F1EA) else Color(0xFF141413),
                contentColor = if (isDark) Color(0xFF141413) else Color.White,
                shape = RoundedCornerShape(8.dp)
            ) {
                Text(
                    text = tooltipText,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        },
        state = tooltipState
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .widthIn(min = 52.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable(enabled = enabled, onClick = onClick)
                .padding(horizontal = 8.dp, vertical = 6.dp)
                .testTag(testTag)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = tooltipText,
                tint = tint,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = label,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                color = tint,
                maxLines = 1
            )
        }
    }
}

@Composable
fun CompressDestinationChoiceDialog(
    selectedCount: Int,
    onDismiss: () -> Unit,
    onCompressToParentFolder: () -> Unit,
    onSelectFolder: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Outlined.Archive,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(
                text = "Compress $selectedCount ${if (selectedCount == 1) "item" else "items"}",
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Choose where to save the ZIP archive:",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f)
                )
                Spacer(modifier = Modifier.height(2.dp))
                Button(
                    onClick = onCompressToParentFolder,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("fm_compress_parent_button")
                ) {
                    Text("Compress to parent folder")
                }
                OutlinedButton(
                    onClick = onSelectFolder,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("fm_compress_select_folder_button")
                ) {
                    Text("Select folder")
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("fm_compress_cancel_button")
            ) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun TagAssignmentDialog(
    selectedFiles: List<File>,
    repository: FileManagerRepository,
    onDismiss: () -> Unit,
    onTagsChanged: () -> Unit
) {
    val selectedPaths = remember(selectedFiles) { selectedFiles.map { it.absolutePath } }
    var tags by remember { mutableStateOf(repository.loadTags()) }
    var assignedTagIds by remember(selectedPaths) { mutableStateOf(repository.getTagsForPaths(selectedPaths)) }
    var newTagName by remember { mutableStateOf("") }
    var tagToRename by remember { mutableStateOf<FileTag?>(null) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("fm_tag_assignment_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
            ) {
                Text(
                    text = "Tag ${selectedFiles.size} ${if (selectedFiles.size == 1) "item" else "items"}",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Tap a tag to apply or tap pencil to rename.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.58f)
                )

                Spacer(modifier = Modifier.height(10.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp),
                    contentPadding = PaddingValues(vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(tags, key = { it.id }) { tag ->
                        val isChecked = assignedTagIds.contains(tag.id)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    val nextChecked = !isChecked
                                    repository.setTagForPaths(selectedPaths, tag.id, nextChecked)
                                    assignedTagIds = repository.getTagsForPaths(selectedPaths)
                                    onTagsChanged()
                                }
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = isChecked,
                                onCheckedChange = { checked ->
                                    repository.setTagForPaths(selectedPaths, tag.id, checked)
                                    assignedTagIds = repository.getTagsForPaths(selectedPaths)
                                    onTagsChanged()
                                }
                            )
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(Color(tag.colorArgb))
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = tag.name,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = { tagToRename = tag },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Edit,
                                    contentDescription = "Edit tag ${tag.name}",
                                    tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.58f),
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = newTagName,
                        onValueChange = { newTagName = it },
                        label = { Text("New tag name") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            val clean = newTagName.trim()
                            if (clean.isNotEmpty()) {
                                val updated = repository.createTag(clean)
                                val created = updated.firstOrNull { it.name.equals(clean, ignoreCase = true) }
                                if (created != null) {
                                    repository.setTagForPaths(selectedPaths, created.id, true)
                                }
                                tags = updated
                                assignedTagIds = repository.getTagsForPaths(selectedPaths)
                                newTagName = ""
                                onTagsChanged()
                            }
                        },
                        enabled = newTagName.isNotBlank(),
                        modifier = Modifier.height(48.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Add tag", modifier = Modifier.size(18.dp))
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    Button(onClick = onDismiss) {
                        Text("Done")
                    }
                }
            }
        }
    }

    tagToRename?.let { targetTag ->
        RenameTagDialog(
            currentName = targetTag.name,
            onDismiss = { tagToRename = null },
            onConfirm = { newName ->
                tagToRename = null
                tags = repository.renameTag(targetTag.id, newName)
                onTagsChanged()
            }
        )
    }
}

@Composable
fun RenameTagDialog(
    currentName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var edited by remember(currentName) { mutableStateOf(currentName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename tag", fontWeight = FontWeight.SemiBold) },
        text = {
            OutlinedTextField(
                value = edited,
                onValueChange = { edited = it },
                label = { Text("Tag name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(edited.trim()) },
                enabled = edited.isNotBlank() && edited.trim() != currentName
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun AddToSafePickerDialog(
    repository: FileManagerRepository,
    onDismiss: () -> Unit,
    onLockSelectedFiles: (List<File>) -> Unit
) {
    val root = remember { repository.rootStorageDir }
    val quickRoots = remember {
        listOf(
            "Internal" to root,
            "Downloads" to repository.resolveDownloadsDir(),
            "Documents" to File(root, "Documents"),
            "Pictures" to File(root, "Pictures"),
            "DCIM" to File(root, "DCIM")
        ).filter { it.second.exists() && it.second.isDirectory }
    }

    var currentDir by remember { mutableStateOf(root) }
    var items by remember { mutableStateOf<List<File>>(emptyList()) }
    var pickedPaths by remember { mutableStateOf<Set<String>>(emptySet()) }

    LaunchedEffect(currentDir.absolutePath) {
        items = repository.listDirectory(currentDir, repository.loadSortOption(), showHidden = false)
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("fm_add_to_safe_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (currentDir.absolutePath != root.absolutePath && currentDir.parentFile != null) {
                        IconButton(
                            onClick = { currentDir = currentDir.parentFile ?: root },
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Parent folder"
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Encrypt into Private Safe",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (currentDir.absolutePath == root.absolutePath) "Internal Storage" else currentDir.name,
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.58f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (quickRoots.isNotEmpty()) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        contentPadding = PaddingValues(top = 8.dp, bottom = 4.dp)
                    ) {
                        items(quickRoots, key = { it.second.absolutePath }) { (label, dir) ->
                            val selected = currentDir.absolutePath == dir.absolutePath
                            Surface(
                                onClick = { currentDir = dir },
                                shape = CircleShape,
                                color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                                )
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 11.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 8.dp),
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                )

                if (items.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(170.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (!repository.hasFullFileAccess()) {
                                "Grant All Files Access to browse device folders"
                            } else {
                                "No files or folders here"
                            },
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 160.dp, max = 290.dp),
                        contentPadding = PaddingValues(vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        items(items, key = { it.absolutePath }) { item ->
                            val isPicked = pickedPaths.contains(item.absolutePath)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        if (isPicked) MaterialTheme.colorScheme.primary.copy(alpha = 0.08f) else Color.Transparent
                                    )
                                    .clickable {
                                        if (item.isDirectory) {
                                            currentDir = item
                                        } else {
                                            val next = pickedPaths.toMutableSet()
                                            if (!next.add(item.absolutePath)) next.remove(item.absolutePath)
                                            pickedPaths = next
                                        }
                                    }
                                    .padding(horizontal = 6.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (item.isDirectory) {
                                    Icon(
                                        imageVector = Icons.Filled.Folder,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(26.dp)
                                    )
                                } else {
                                    MediaThumbnailOrIcon(
                                        name = item.name,
                                        path = item.absolutePath,
                                        extension = item.extension,
                                        sizeDp = 30,
                                        cornerRadius = 8.dp
                                    )
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.name,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (item.isDirectory) "Tap to open folder" else formatFileSize(item.length()),
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.56f),
                                        maxLines = 1
                                    )
                                }
                                if (item.isDirectory) {
                                    Icon(
                                        imageVector = Icons.Default.ChevronRight,
                                        contentDescription = "Open folder",
                                        tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
                                        modifier = Modifier.size(18.dp)
                                    )
                                } else {
                                    Icon(
                                        imageVector = if (isPicked) Icons.Filled.CheckCircle else Icons.Outlined.CheckBoxOutlineBlank,
                                        contentDescription = if (isPicked) "Selected" else "Select file",
                                        tint = if (isPicked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f),
                                        modifier = Modifier
                                            .padding(end = 6.dp)
                                            .size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("Cancel")
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        enabled = pickedPaths.isNotEmpty(),
                        onClick = { onLockSelectedFiles(pickedPaths.map { File(it) }) }
                    ) {
                        Icon(Icons.Outlined.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Lock (${pickedPaths.size})")
                    }
                }
            }
        }
    }
}

@Composable
fun NewFolderDialog(
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var folderName by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New folder", fontWeight = FontWeight.SemiBold) },
        text = {
            OutlinedTextField(
                value = folderName,
                onValueChange = { folderName = it },
                label = { Text("Folder name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(folderName.trim()) },
                enabled = folderName.isNotBlank()
            ) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun RenameItemDialog(
    currentName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var editedName by remember(currentName) { mutableStateOf(currentName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename", fontWeight = FontWeight.SemiBold) },
        text = {
            OutlinedTextField(
                value = editedName,
                onValueChange = { editedName = it },
                label = { Text("Name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(editedName.trim()) },
                enabled = editedName.isNotBlank() && editedName.trim() != currentName
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

object PermanentDeleteDialogPolicy {
    val cyclingExtensions: List<String> = listOf("jpg", "docx", "mp3", "zip")

    fun formatTitle(itemCount: Int, isEmptyTrash: Boolean): String {
        return when {
            isEmptyTrash -> "Empty Trash?"
            itemCount <= 1 -> "Delete 1 file permanently?"
            else -> "Delete $itemCount files permanently?"
        }
    }

    fun formatSubtitle(isEmptyTrash: Boolean): String {
        return if (isEmptyTrash) {
            "All items in Recently deleted will be removed permanently."
        } else {
            "This is permanent and cannot be undone."
        }
    }

    fun confirmLabel(isEmptyTrash: Boolean): String {
        return if (isEmptyTrash) "Empty Trash" else "Delete forever"
    }
}

enum class TrashShatterPhase {
    IDLE,
    RISE,
    SHATTER
}

data class TrashRisingCardSpec(
    val extension: String,
    val tagText: String,
    val accentHex: Long,
    val slotIndex: Int,
    val offsetXFrac: Float,
    val restTiltDeg: Float,
    val riseDelayMs: Long
)

data class ShatterFragment(
    val id: Int,
    val originXFrac: Float,
    val originYFrac: Float,
    val vxFracPerSec: Float,
    val vyFracPerSec: Float,
    val gravityFracPerSec2: Float,
    val startAngleDeg: Float,
    val spinDegPerSec: Float,
    val sizeFraction: Float,
    val colorHex: Long,
    val isTriangle: Boolean
)

data class ShatterFragmentState(
    val xFrac: Float,
    val yFrac: Float,
    val rotationDeg: Float,
    val alpha: Float,
    val scale: Float,
    val sizeFraction: Float,
    val colorHex: Long,
    val isTriangle: Boolean
)

data class TrashShatterSnapshot(
    val phase: TrashShatterPhase,
    val normalizedProgress: Float,
    val riseAmount: Float,
    val cardAlpha: Float,
    val shockwaveProgress: Float,
    val fragmentStates: List<ShatterFragmentState>
)

object TrashShatterStateMachine {
    const val RISE_DURATION_MS = 420L
    const val SHATTER_DURATION_MS = 760L

    fun easeOutBack(t: Float): Float {
        val clamped = t.coerceIn(0f, 1f)
        val c1 = 1.70158f
        val c3 = c1 + 1f
        val u = clamped - 1f
        return 1f + c3 * u * u * u + c1 * u * u
    }

    fun buildRisingCards(
        extensions: List<String>,
        isDark: Boolean = false
    ): List<TrashRisingCardSpec> {
        val cleaned = extensions
            .map { FileTypeIconPaletteRegistry.normalizeExtension(it) }
            .filter { it.isNotEmpty() }
            .distinct()
        val chosen = if (cleaned.isNotEmpty()) {
            cleaned.take(3)
        } else {
            PermanentDeleteDialogPolicy.cyclingExtensions.take(3)
        }
        val offsets = when (chosen.size) {
            1 -> listOf(0f)
            2 -> listOf(-0.085f, 0.085f)
            else -> listOf(-0.145f, 0.145f, 0f)
        }
        val tilts = when (chosen.size) {
            1 -> listOf(0f)
            2 -> listOf(-6f, 6f)
            else -> listOf(-9f, 9f, 0f)
        }
        return chosen.mapIndexed { idx, ext ->
            val spec = FileTypeIconPaletteRegistry.specForExtension(ext)
            TrashRisingCardSpec(
                extension = ext,
                tagText = spec.tagText,
                accentHex = if (isDark) spec.darkAccentHex else spec.accentLightHex,
                slotIndex = idx,
                offsetXFrac = offsets[idx],
                restTiltDeg = tilts[idx],
                riseDelayMs = idx * 55L
            )
        }
    }

    fun buildFragments(
        extensions: List<String>,
        isDark: Boolean = false,
        seed: Int = 1337,
        count: Int = 26
    ): List<ShatterFragment> {
        val cards = buildRisingCards(extensions, isDark)
        val palette = (cards.map { it.accentHex } + listOf(
            if (isDark) FileTypeIconPaletteRegistry.CRIMSON_LIGHT else FileTypeIconPaletteRegistry.CRIMSON,
            if (isDark) FileTypeIconPaletteRegistry.COBALT_LIGHT else FileTypeIconPaletteRegistry.COBALT,
            if (isDark) FileTypeIconPaletteRegistry.EMERALD_LIGHT else FileTypeIconPaletteRegistry.EMERALD,
            if (isDark) FileTypeIconPaletteRegistry.SLATE_LIGHT else FileTypeIconPaletteRegistry.SLATE
        )).distinct()

        var state = seed.toLong() and 0xFFFFFFFFL
        fun nextUnit(): Float {
            state = (state * 1664525L + 1013904223L) and 0xFFFFFFFFL
            return (state.toDouble() / 0xFFFFFFFFL.toDouble()).toFloat()
        }

        return List(count.coerceAtLeast(1)) { idx ->
            val ox = 0.37f + nextUnit() * 0.26f
            val oy = 0.34f + nextUnit() * 0.30f
            val dirBias = (ox - 0.5f) * 2.8f
            val vx = dirBias + (nextUnit() - 0.5f) * 1.15f
            val vy = -(0.28f + nextUnit() * 0.92f)
            val gravity = 1.65f + nextUnit() * 0.95f
            val startAngle = nextUnit() * 360f
            val spin = (nextUnit() - 0.5f) * 860f
            val sizeFrac = 0.042f + nextUnit() * 0.044f
            val colorHex = palette[idx % palette.size]
            val isTriangle = (idx % 3) != 0
            ShatterFragment(
                id = idx,
                originXFrac = ox,
                originYFrac = oy,
                vxFracPerSec = vx,
                vyFracPerSec = vy,
                gravityFracPerSec2 = gravity,
                startAngleDeg = startAngle,
                spinDegPerSec = spin,
                sizeFraction = sizeFrac,
                colorHex = colorHex,
                isTriangle = isTriangle
            )
        }
    }

    fun evaluate(
        phase: TrashShatterPhase,
        elapsedMs: Long,
        extensions: List<String> = PermanentDeleteDialogPolicy.cyclingExtensions,
        isDark: Boolean = false,
        seed: Int = 1337
    ): TrashShatterSnapshot {
        val safeElapsed = elapsedMs.coerceAtLeast(0L)
        return when (phase) {
            TrashShatterPhase.IDLE -> TrashShatterSnapshot(
                phase = TrashShatterPhase.IDLE,
                normalizedProgress = 0f,
                riseAmount = 0f,
                cardAlpha = 0f,
                shockwaveProgress = 0f,
                fragmentStates = emptyList()
            )

            TrashShatterPhase.RISE -> {
                val norm = (safeElapsed.toFloat() / RISE_DURATION_MS).coerceIn(0f, 1f)
                val rise = easeOutBack(norm)
                val alpha = (norm / 0.35f).coerceIn(0f, 1f)
                TrashShatterSnapshot(
                    phase = TrashShatterPhase.RISE,
                    normalizedProgress = norm,
                    riseAmount = rise,
                    cardAlpha = alpha,
                    shockwaveProgress = 0f,
                    fragmentStates = emptyList()
                )
            }

            TrashShatterPhase.SHATTER -> {
                val norm = (safeElapsed.toFloat() / SHATTER_DURATION_MS).coerceIn(0f, 1f)
                val tSec = (safeElapsed.coerceAtMost(SHATTER_DURATION_MS)).toFloat() / 1000f
                val cardAlpha = (1f - norm / 0.14f).coerceIn(0f, 1f)
                val shockwave = (norm / 0.55f).coerceIn(0f, 1f)
                val fragments = buildFragments(extensions, isDark, seed).map { frag ->
                    val x = frag.originXFrac + frag.vxFracPerSec * tSec
                    val y = frag.originYFrac + frag.vyFracPerSec * tSec + 0.5f * frag.gravityFracPerSec2 * tSec * tSec
                    val rot = frag.startAngleDeg + frag.spinDegPerSec * tSec
                    val alpha = (1f - norm * norm).coerceIn(0f, 1f)
                    val scale = (1f - 0.32f * norm).coerceIn(0.45f, 1f)
                    ShatterFragmentState(
                        xFrac = x,
                        yFrac = y,
                        rotationDeg = rot,
                        alpha = alpha,
                        scale = scale,
                        sizeFraction = frag.sizeFraction,
                        colorHex = frag.colorHex,
                        isTriangle = frag.isTriangle
                    )
                }
                TrashShatterSnapshot(
                    phase = TrashShatterPhase.SHATTER,
                    normalizedProgress = norm,
                    riseAmount = 1f,
                    cardAlpha = cardAlpha,
                    shockwaveProgress = shockwave,
                    fragmentStates = fragments
                )
            }
        }
    }
}

@Composable
fun PermanentDeleteBottomSheet(
    itemCount: Int,
    isEmptyTrash: Boolean = false,
    previewExtensions: List<String> = emptyList(),
    onDismiss: () -> Unit,
    onConfirmDelete: () -> Unit
) {
    val isDark = MaterialTheme.colorScheme.background == ClaudeOnyx
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val initialOffsetPx = remember(density) { with(density) { 56.dp.toPx() } }
    val exitOffsetPx = remember(density) { with(density) { 36.dp.toPx() } }

    val scrimAlpha = remember { Animatable(0f) }
    val cardAlpha = remember { Animatable(0f) }
    val cardOffsetY = remember { Animatable(initialOffsetPx) }
    val cardScale = remember { Animatable(0.92f) }

    var shatterPhase by remember { mutableStateOf(TrashShatterPhase.RISE) }
    var phaseElapsedMs by remember { mutableLongStateOf(0L) }
    var isConfirming by remember { mutableStateOf(false) }
    var isExiting by remember { mutableStateOf(false) }

    val risingCards = remember(previewExtensions, isDark) {
        TrashShatterStateMachine.buildRisingCards(previewExtensions, isDark)
    }

    LaunchedEffect(Unit) {
        coroutineScope {
            launch { scrimAlpha.animateTo(0.52f, tween(180)) }
            launch { cardAlpha.animateTo(1f, tween(180)) }
            launch {
                cardOffsetY.animateTo(
                    0f,
                    spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )
                )
            }
            launch {
                cardScale.animateTo(
                    1f,
                    spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )
                )
            }
        }
    }

    fun closeWithAnimation(afterClose: () -> Unit) {
        if (isExiting) return
        isExiting = true
        scope.launch {
            coroutineScope {
                launch { scrimAlpha.animateTo(0f, tween(150)) }
                launch { cardAlpha.animateTo(0f, tween(150)) }
                launch { cardOffsetY.animateTo(exitOffsetPx, tween(150)) }
                launch { cardScale.animateTo(0.94f, tween(150)) }
            }
            afterClose()
        }
    }

    LaunchedEffect(shatterPhase) {
        when (shatterPhase) {
            TrashShatterPhase.IDLE -> {
                phaseElapsedMs = 0L
            }

            TrashShatterPhase.RISE -> {
                val maxRiseDuration = TrashShatterStateMachine.RISE_DURATION_MS +
                    ((risingCards.lastOrNull()?.riseDelayMs) ?: 0L)
                var startNanos = -1L
                while (shatterPhase == TrashShatterPhase.RISE) {
                    val elapsed = withFrameNanos { frameNanos ->
                        if (startNanos < 0L) startNanos = frameNanos
                        (frameNanos - startNanos) / 1_000_000L
                    }
                    phaseElapsedMs = elapsed.coerceAtMost(maxRiseDuration)
                    if (elapsed >= maxRiseDuration) break
                }
            }

            TrashShatterPhase.SHATTER -> {
                var startNanos = -1L
                while (shatterPhase == TrashShatterPhase.SHATTER) {
                    val elapsed = withFrameNanos { frameNanos ->
                        if (startNanos < 0L) startNanos = frameNanos
                        (frameNanos - startNanos) / 1_000_000L
                    }
                    phaseElapsedMs = elapsed
                    if (elapsed >= TrashShatterStateMachine.SHATTER_DURATION_MS) {
                        closeWithAnimation(onConfirmDelete)
                        break
                    }
                }
            }
        }
    }

    val cancelAndReset: () -> Unit = {
        if (!isExiting && !isConfirming) {
            shatterPhase = TrashShatterPhase.IDLE
            closeWithAnimation(onDismiss)
        }
    }

    Dialog(
        onDismissRequest = cancelAndReset,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        BackHandler(enabled = !isExiting && !isConfirming) {
            cancelAndReset()
        }

        val bannerBg = if (isDark) Color(0xFF1E293B) else Color(0xFFEEF2F7)
        val gridLineColor = if (isDark) Color(0xFF334155).copy(alpha = 0.45f) else Color(0xFFCBD5E1).copy(alpha = 0.55f)
        val cardSurfaceColor = if (isDark) Color(0xFF0F172A) else Color.White
        val docPaperColor = if (isDark) Color(0xFF283548) else Color.White
        val docBorderColor = if (isDark) Color(0xFF475569) else Color(0xFFCBD5E1)
        val destructiveBg = if (isDark) Color(0xFFF87171) else Color(0xFFC62828)
        val destructiveFg = if (isDark) Color(0xFF0F172A) else Color.White

        val snapshot = TrashShatterStateMachine.evaluate(
            phase = shatterPhase,
            elapsedMs = phaseElapsedMs,
            extensions = previewExtensions,
            isDark = isDark
        )

        Box(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = scrimAlpha.value))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = cancelAndReset
                    )
            )

            Surface(
                shape = RoundedCornerShape(28.dp),
                color = cardSurfaceColor,
                tonalElevation = 6.dp,
                shadowElevation = 16.dp,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 24.dp)
                    .widthIn(max = 360.dp)
                    .fillMaxWidth()
                    .graphicsLayer {
                        translationY = cardOffsetY.value
                        scaleX = cardScale.value
                        scaleY = cardScale.value
                        alpha = cardAlpha.value
                    }
                    .testTag("permanent_delete_sheet")
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // PART 1: Animated Upper Canvas Zone (strictly clipped above divider)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(132.dp)
                            .clipToBounds()
                            .background(bannerBg)
                            .testTag("perm_delete_shatter_zone")
                    ) {
                        Canvas(
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("perm_delete_cycling_icon")
                        ) {
                            val w = size.width
                            val h = size.height

                            // Subtle tonal architectural grid lines
                            val step = h / 4f
                            for (row in 1..3) {
                                val y = row * step
                                drawLine(
                                    color = gridLineColor,
                                    start = Offset(0f, y),
                                    end = Offset(w, y),
                                    strokeWidth = 1f
                                )
                            }

                            // Soft Crimson floor glow behind rising cards
                            drawCircle(
                                color = destructiveBg.copy(alpha = if (isDark) 0.14f else 0.08f),
                                radius = h * 0.48f,
                                center = Offset(w * 0.5f, h * 0.54f)
                            )

                            // Draw rising / resting tactile dog-ear file cards
                            if (snapshot.cardAlpha > 0.01f && risingCards.isNotEmpty()) {
                                val cardW = h * 0.42f
                                val cardH = h * 0.54f
                                val fold = cardW * 0.26f
                                val cornerR = cardW * 0.14f

                                risingCards.forEach { spec ->
                                    val perCardRise = if (shatterPhase == TrashShatterPhase.RISE) {
                                        val localElapsed = (phaseElapsedMs - spec.riseDelayMs).coerceAtLeast(0L)
                                        val localNorm = (localElapsed.toFloat() / TrashShatterStateMachine.RISE_DURATION_MS).coerceIn(0f, 1f)
                                        TrashShatterStateMachine.easeOutBack(localNorm)
                                    } else {
                                        snapshot.riseAmount
                                    }
                                    val perCardAlpha = if (shatterPhase == TrashShatterPhase.RISE) {
                                        val localElapsed = (phaseElapsedMs - spec.riseDelayMs).coerceAtLeast(0L)
                                        (localElapsed.toFloat() / (TrashShatterStateMachine.RISE_DURATION_MS * 0.35f)).coerceIn(0f, 1f)
                                    } else {
                                        snapshot.cardAlpha
                                    }

                                    if (perCardAlpha > 0.01f) {
                                        val startY = h + cardH * 0.65f
                                        val targetY = h * 0.50f
                                        val cy = startY + (targetY - startY) * perCardRise
                                        val cx = w * (0.5f + spec.offsetXFrac)
                                        val cardScaleDraw = if (shatterPhase == TrashShatterPhase.SHATTER) {
                                            1f + (1f - snapshot.cardAlpha) * 0.16f
                                        } else {
                                            1f
                                        }

                                        rotate(
                                            degrees = spec.restTiltDeg * perCardRise.coerceIn(0f, 1.15f),
                                            pivot = Offset(cx, cy)
                                        ) {
                                            val halfW = (cardW * cardScaleDraw) / 2f
                                            val halfH = (cardH * cardScaleDraw) / 2f
                                            val cLeft = cx - halfW
                                            val cTop = cy - halfH
                                            val cRight = cx + halfW
                                            val cBottom = cy + halfH

                                            val pagePath = Path().apply {
                                                moveTo(cLeft + cornerR, cTop)
                                                lineTo(cRight - fold, cTop)
                                                lineTo(cRight, cTop + fold)
                                                lineTo(cRight, cBottom - cornerR)
                                                quadraticBezierTo(cRight, cBottom, cRight - cornerR, cBottom)
                                                lineTo(cLeft + cornerR, cBottom)
                                                quadraticBezierTo(cLeft, cBottom, cLeft, cBottom - cornerR)
                                                lineTo(cLeft, cTop + cornerR)
                                                quadraticBezierTo(cLeft, cTop, cLeft + cornerR, cTop)
                                                close()
                                            }
                                            drawPath(
                                                path = pagePath,
                                                color = docPaperColor.copy(alpha = perCardAlpha)
                                            )
                                            drawPath(
                                                path = pagePath,
                                                color = docBorderColor.copy(alpha = perCardAlpha),
                                                style = Stroke(width = 1.6f)
                                            )

                                            // Colored header pill & folded tab inside rising card
                                            val accentColor = Color(spec.accentHex)
                                            drawRoundRect(
                                                color = accentColor.copy(alpha = 0.20f * perCardAlpha),
                                                topLeft = Offset(cLeft + cardW * 0.16f, cTop + cardH * 0.24f),
                                                size = Size(cardW * 0.56f, cardH * 0.16f),
                                                cornerRadius = CornerRadius(4f, 4f)
                                            )
                                            drawRoundRect(
                                                color = accentColor.copy(alpha = perCardAlpha),
                                                topLeft = Offset(cLeft + cardW * 0.14f, cBottom - cardH * 0.30f),
                                                size = Size(cardW * 0.72f, cardH * 0.18f),
                                                cornerRadius = CornerRadius(5f, 5f)
                                            )
                                        }
                                    }
                                }
                            }

                            // Crisp shockwave ring & geometric shards during SHATTER
                            if (shatterPhase == TrashShatterPhase.SHATTER) {
                                if (snapshot.shockwaveProgress < 1f) {
                                    val ringRadius = h * (0.16f + snapshot.shockwaveProgress * 0.42f)
                                    val ringAlpha = (1f - snapshot.shockwaveProgress) * 0.55f
                                    drawCircle(
                                        color = destructiveBg.copy(alpha = ringAlpha),
                                        radius = ringRadius,
                                        center = Offset(w * 0.5f, h * 0.5f),
                                        style = Stroke(width = 3.2f * (1f - snapshot.shockwaveProgress * 0.6f))
                                    )
                                }

                                snapshot.fragmentStates.forEach { frag ->
                                    if (frag.alpha > 0.01f) {
                                        val fx = frag.xFrac * w
                                        val fy = frag.yFrac * h
                                        val s = h * frag.sizeFraction * frag.scale
                                        val fragColor = Color(frag.colorHex).copy(alpha = frag.alpha)
                                        rotate(degrees = frag.rotationDeg, pivot = Offset(fx, fy)) {
                                            if (frag.isTriangle) {
                                                val tri = Path().apply {
                                                    moveTo(fx, fy - s)
                                                    lineTo(fx + s * 0.9f, fy + s * 0.75f)
                                                    lineTo(fx - s * 0.9f, fy + s * 0.75f)
                                                    close()
                                                }
                                                drawPath(path = tri, color = fragColor)
                                            } else {
                                                drawRoundRect(
                                                    color = fragColor,
                                                    topLeft = Offset(fx - s * 0.75f, fy - s * 0.55f),
                                                    size = Size(s * 1.5f, s * 1.1f),
                                                    cornerRadius = CornerRadius(s * 0.25f, s * 0.25f)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider(
                        thickness = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                    )

                    // PART 2: Static Lower Confirmation Box
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 22.dp)
                    ) {
                        Text(
                            text = PermanentDeleteDialogPolicy.formatTitle(itemCount, isEmptyTrash),
                            style = MaterialTheme.typography.headlineSmall,
                            fontSize = 21.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = PermanentDeleteDialogPolicy.formatSubtitle(isEmptyTrash),
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f)
                        )
                        Spacer(modifier = Modifier.height(24.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(
                                onClick = cancelAndReset,
                                enabled = !isConfirming && !isExiting,
                                modifier = Modifier.testTag("perm_delete_cancel")
                            ) {
                                Text("Cancel")
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Button(
                                onClick = {
                                    if (!isConfirming && !isExiting) {
                                        isConfirming = true
                                        phaseElapsedMs = 0L
                                        shatterPhase = TrashShatterPhase.SHATTER
                                    }
                                },
                                enabled = !isConfirming && !isExiting,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = destructiveBg,
                                    contentColor = destructiveFg
                                ),
                                shape = RoundedCornerShape(100.dp),
                                modifier = Modifier.testTag("perm_delete_confirm")
                            ) {
                                Text(
                                    text = PermanentDeleteDialogPolicy.confirmLabel(isEmptyTrash),
                                    fontWeight = FontWeight.SemiBold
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
fun DeleteConfirmDialog(
    itemCount: Int,
    alreadyInTrashOrSafe: Boolean,
    previewExtensions: List<String> = emptyList(),
    onDismiss: () -> Unit,
    onMoveToTrash: () -> Unit,
    onDeletePermanently: () -> Unit
) {
    if (alreadyInTrashOrSafe) {
        PermanentDeleteBottomSheet(
            itemCount = itemCount,
            isEmptyTrash = false,
            previewExtensions = previewExtensions,
            onDismiss = onDismiss,
            onConfirmDelete = onDeletePermanently
        )
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                "Delete $itemCount ${if (itemCount == 1) "item" else "items"}?",
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            val itemLabel = if (itemCount == 1) "item" else "items"
            Text(
                "Move $itemCount $itemLabel to Recently deleted? You can restore them later.",
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f)
            )
        },
        confirmButton = {
            Button(onClick = onMoveToTrash) {
                Text("Move to Trash")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun FolderDestinationPickerDialog(
    action: PendingFolderAction,
    repository: FileManagerRepository,
    onDismiss: () -> Unit,
    onSelectDestination: (File) -> Unit,
    confirmLabelOverride: String? = null,
    initialDirOverride: File? = null,
    extraQuickRoots: List<Pair<String, File>> = emptyList()
) {
    val root = remember { repository.rootStorageDir }
    val removableRoots = remember(repository) {
        repository.getRemovableVolumes()
            .filter { File(it.rootPath).exists() && File(it.rootPath).isDirectory }
            .map { it.label to File(it.rootPath) }
    }
    val autoExtractParentRoot = remember(action, extraQuickRoots) {
        if (action is PendingFolderAction.Extract && extraQuickRoots.isEmpty()) {
            com.example.core.archive.ArchiveActionHelper.resolveQuickExtractParentRoot(
                archiveFile = action.files.firstOrNull()
            )
        } else {
            null
        }
    }
    val quickRoots = remember(root, removableRoots, extraQuickRoots, autoExtractParentRoot) {
        (
            (extraQuickRoots + listOfNotNull(autoExtractParentRoot)) +
            listOf(
                "Internal Storage" to root,
                "Downloads" to repository.resolveDownloadsDir(),
                "Documents" to File(root, "Documents"),
                "Pictures" to File(root, "Pictures")
            )
            ).filter { it.second.exists() && it.second.isDirectory }
            .distinctBy { it.second.absolutePath }
    }
    val volumeRoots = remember(root, removableRoots) {
        (listOf("Internal Storage" to root) + removableRoots).distinctBy { it.second.absolutePath }
    }

    var currentDir by remember(initialDirOverride?.absolutePath) {
        mutableStateOf(
            initialDirOverride?.takeIf { it.exists() && it.isDirectory }
                ?: autoExtractParentRoot?.second?.takeIf { it.exists() && it.isDirectory }
                ?: root
        )
    }
    var entries by remember { mutableStateOf<List<File>>(emptyList()) }
    var refreshTick by remember { mutableIntStateOf(0) }
    var showCreateFolder by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val activeVolume = remember(currentDir.absolutePath, volumeRoots) {
        volumeRoots.firstOrNull { (_, volDir) ->
            val p = currentDir.absolutePath.trimEnd('/')
            val v = volDir.absolutePath.trimEnd('/')
            p == v || p.startsWith("$v/")
        } ?: ("Internal Storage" to root)
    }

    LaunchedEffect(currentDir.absolutePath, refreshTick) {
        entries = repository.listDirectory(currentDir, FileSortOption.NAME_ASC)
    }

    val verb = confirmLabelOverride ?: when (action) {
        is PendingFolderAction.Copy -> "Copy here"
        is PendingFolderAction.Move -> "Move here"
        is PendingFolderAction.Compress -> "Compress here"
        is PendingFolderAction.Extract -> "Extract here"
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        if (currentDir.absolutePath != activeVolume.second.absolutePath && currentDir.parentFile != null) {
                            IconButton(
                                onClick = { currentDir = currentDir.parentFile ?: activeVolume.second },
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Parent folder"
                                )
                            }
                        }
                        Text(
                            text = if (currentDir.absolutePath == activeVolume.second.absolutePath) {
                                activeVolume.first
                            } else {
                                currentDir.name
                            },
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 16.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = { showCreateFolder = true },
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CreateNewFolder,
                            contentDescription = "New folder",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                if (quickRoots.isNotEmpty()) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        contentPadding = PaddingValues(top = 6.dp, bottom = 4.dp)
                    ) {
                        items(quickRoots, key = { it.second.absolutePath }) { (name, dir) ->
                            val selected = currentDir.absolutePath == dir.absolutePath
                            Surface(
                                onClick = { currentDir = dir },
                                shape = CircleShape,
                                color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                                )
                            ) {
                                Text(
                                    text = name,
                                    fontSize = 11.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 8.dp),
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                )

                if (entries.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(160.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (!repository.hasFullFileAccess()) {
                                "Grant All Files Access to browse subfolders"
                            } else {
                                "No items here"
                            },
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 140.dp, max = 270.dp),
                        contentPadding = PaddingValues(vertical = 4.dp)
                    ) {
                        items(entries, key = { it.absolutePath }) { entry ->
                            if (entry.isDirectory) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable { currentDir = entry }
                                        .padding(horizontal = 8.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Folder,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(24.dp)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(
                                        text = entry.name,
                                        fontSize = 14.sp,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Icon(
                                        imageVector = Icons.Default.ChevronRight,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            } else {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .alpha(0.45f)
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    MediaThumbnailOrIcon(
                                        name = entry.name,
                                        path = entry.absolutePath,
                                        extension = entry.extension,
                                        sizeDp = 28,
                                        cornerRadius = 7.dp
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = entry.name,
                                            fontSize = 13.5.sp,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = formatFileSize(entry.length()),
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("Cancel")
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(onClick = { onSelectDestination(currentDir) }) {
                        Text(verb)
                    }
                }
            }
        }
    }

    if (showCreateFolder) {
        NewFolderDialog(
            onDismiss = { showCreateFolder = false },
            onConfirm = { name ->
                showCreateFolder = false
                scope.launch {
                    val created = repository.createFolder(currentDir, name)
                    created.onSuccess {
                        currentDir = it
                        refreshTick++
                    }
                }
            }
        )
    }
}

/**
 * Conflict resolution dialog shown before background Copy / Move when matching names already exist
 * inside the destination folder.
 */
@Composable
fun ConflictResolutionDialog(
    conflictNames: List<String>,
    destinationFolderName: String,
    onDismiss: () -> Unit,
    onSelectPolicy: (ConflictPolicy) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (conflictNames.size == 1) {
                    "\"${conflictNames.first()}\" already exists"
                } else {
                    "${conflictNames.size} matching items exist"
                },
                fontWeight = FontWeight.SemiBold,
                fontSize = 16.sp
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Choose how to handle matching names in $destinationFolderName:",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f)
                )
                ConflictPolicy.entries.forEach { policy ->
                    Surface(
                        onClick = { onSelectPolicy(policy) },
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("fm_conflict_${policy.name}")
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                            Text(
                                text = policy.title,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = policy.subtitle,
                                fontSize = 11.5.sp,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

/**
 * Floating live progress banner synced to WorkManager's [FileOperationProgress] stream.
 */
@Composable
fun FileOperationProgressBanner(
    progress: FileOperationProgress,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)),
        shadowElevation = 6.dp,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag("fm_operation_progress_banner")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    val statusHeadline = when {
                        progress.isCancelled -> "${progress.operationType.label} cancelled"
                        progress.isFinished && progress.failedCount > 0 ->
                            "${progress.operationType.label}: ${progress.successfulCount} done, ${progress.failedCount} failed"
                        progress.isFinished && progress.skippedCount > 0 && progress.errorMessage != null ->
                            "${progress.operationType.label}: ${progress.successfulCount} done, ${progress.skippedCount} skipped"
                        progress.isFinished ->
                            "${progress.operationType.label} complete (${progress.successfulCount})"
                        else ->
                            "${progress.operationType.label} · ${progress.progressPercent}%"
                    }
                    Text(
                        text = statusHeadline,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    val byteSubtext = if (!progress.isCancelled && progress.totalBytes > 0L) {
                        val mbLabel = com.example.data.filemanager.FileTransferExecutor.formatMbProgress(
                            progress.copiedBytes,
                            progress.totalBytes
                        )
                        if (!progress.isFinished && progress.currentFileName.isNotBlank()) {
                            "$mbLabel · ${progress.currentFileName}"
                        } else {
                            mbLabel
                        }
                    } else {
                        progress.currentFileName
                    }
                    val detailLine = progress.errorMessage?.takeIf { progress.isFinished && it.isNotBlank() }
                        ?: byteSubtext
                    if (detailLine.isNotBlank()) {
                        Text(
                            text = detailLine,
                            fontSize = 11.5.sp,
                            color = if (progress.isFinished && !progress.errorMessage.isNullOrBlank()) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
                            },
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (progress.isRunning) {
                    TextButton(onClick = onCancel) {
                        Text("Cancel", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                    }
                } else {
                    TextButton(onClick = onDismiss) {
                        Text("Dismiss", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            LinearProgressIndicator(
                progress = { (progress.progressPercent.coerceIn(0, 100)) / 100f },
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(CircleShape)
            )
        }
    }
}

@Composable
fun ArchivePasswordDialog(
    archiveName: String,
    attemptsRemaining: Int,
    errorMessage: String?,
    onDismiss: () -> Unit,
    onSubmit: (String) -> Unit
) {
    var password by remember(archiveName) { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Encrypted Archive", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Enter the password to extract \"$archiveName\" ($attemptsRemaining ${if (attemptsRemaining == 1) "try" else "tries"} left).",
                    fontSize = 13.5.sp
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Password") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    isError = !errorMessage.isNullOrBlank(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("fm_archive_password_input")
                )
                if (!errorMessage.isNullOrBlank()) {
                    Text(
                        text = errorMessage,
                        color = MaterialTheme.colorScheme.error,
                        fontSize = 12.sp
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(password) },
                enabled = password.isNotEmpty(),
                modifier = Modifier.testTag("fm_archive_password_confirm")
            ) {
                Text("Extract")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun ArchiveRatioWarningDialog(
    archiveName: String,
    maxRatio: Double,
    declaredBytes: Long,
    onDismiss: () -> Unit,
    onProceed: () -> Unit
) {
    val ratioRounded = maxRatio.roundToInt().coerceAtLeast(100)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Large Expansion Ratio", fontWeight = FontWeight.SemiBold) },
        text = {
            Text(
                text = "\"$archiveName\" has a high compression ratio (~${ratioRounded}:1, estimated ${formatFileSize(declaredBytes)} uncompressed). Continue extracting?",
                fontSize = 13.5.sp
            )
        },
        confirmButton = {
            Button(
                onClick = onProceed,
                modifier = Modifier.testTag("fm_archive_ratio_proceed")
            ) {
                Text("Continue")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun SearchFilterSheetDialog(
    initialFilters: SearchFilters,
    query: String,
    repository: FileManagerRepository,
    volumes: List<StorageVolumeInfo>,
    onDismiss: () -> Unit,
    onReset: () -> Unit,
    onApply: (SearchFilters) -> Unit
) {
    var pendingFilters by remember(initialFilters) { mutableStateOf(initialFilters) }
    var liveMatchCount by remember { mutableStateOf<Int?>(null) }
    var isCountingMatches by remember { mutableStateOf(false) }
    var showCustomDateDialog by remember { mutableStateOf(false) }
    var showCustomSizeDialog by remember { mutableStateOf(false) }
    var showFolderChooserDialog by remember { mutableStateOf(false) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    LaunchedEffect(pendingFilters, query) {
        val hasCriteria = query.trim().isNotEmpty() || pendingFilters.hasSearchCriteria
        if (!hasCriteria) {
            liveMatchCount = null
            isCountingMatches = false
            return@LaunchedEffect
        }
        isCountingMatches = true
        delay(150L)
        liveMatchCount = runCatching {
            repository.countMatchingSearchFiles(query, pendingFilters)
        }.getOrNull()
        isCountingMatches = false
    }

    val typeIcon: (SearchTypeFilter) -> ImageVector = { filter ->
        when (filter) {
            SearchTypeFilter.ALL -> Icons.Outlined.Apps
            SearchTypeFilter.IMAGES -> Icons.Outlined.Image
            SearchTypeFilter.VIDEOS -> Icons.Outlined.VideoFile
            SearchTypeFilter.AUDIO -> Icons.Outlined.AudioFile
            SearchTypeFilter.DOCUMENTS -> Icons.Outlined.Description
            SearchTypeFilter.APKS -> Icons.Outlined.Android
            SearchTypeFilter.ARCHIVES -> Icons.Outlined.FolderZip
            SearchTypeFilter.FOLDERS -> Icons.Filled.Folder
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        modifier = Modifier.testTag("fm_search_filter_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp)
                .padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Filter & Sort Search",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                TextButton(
                    onClick = {
                        pendingFilters = SearchFilters()
                        onReset()
                    },
                    modifier = Modifier.testTag("fm_filter_sheet_reset")
                ) {
                    Text("Reset")
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 430.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // File Type
                FilterSectionHeader("File type")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    SearchTypeFilter.entries.forEach { filter ->
                        val selected = pendingFilters.type == filter
                        Surface(
                            onClick = { pendingFilters = pendingFilters.copy(type = filter) },
                            shape = CircleShape,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            border = BorderStroke(
                                1.dp,
                                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
                            ),
                            modifier = Modifier.testTag("fm_filter_sheet_type_${filter.name}")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                            ) {
                                Icon(
                                    imageVector = typeIcon(filter),
                                    contentDescription = null,
                                    tint = if (selected) Color.White else MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = filter.label,
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

                // Date Range
                FilterSectionHeader("Date modified")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    SearchDateRange.entries.forEach { range ->
                        val selected = pendingFilters.dateRange == range
                        val label = if (range == SearchDateRange.CUSTOM && selected &&
                            pendingFilters.customDateFromMs != null
                        ) {
                            val fmt = SimpleDateFormat("MMM d", java.util.Locale.getDefault())
                            val fromTxt = fmt.format(java.util.Date(pendingFilters.customDateFromMs!!))
                            val toTxt = pendingFilters.customDateToMs?.let { fmt.format(java.util.Date(it)) }
                            if (toTxt != null) "$fromTxt – $toTxt" else "From $fromTxt"
                        } else {
                            range.label
                        }
                        FilterChipPill(
                            label = label,
                            selected = selected,
                            testTag = "fm_filter_sheet_date_${range.name}",
                            onClick = {
                                if (range == SearchDateRange.CUSTOM) {
                                    showCustomDateDialog = true
                                } else {
                                    pendingFilters = pendingFilters.copy(
                                        dateRange = range,
                                        customDateFromMs = null,
                                        customDateToMs = null
                                    )
                                }
                            }
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

                // Size Range
                FilterSectionHeader("File size")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    SearchSizeRange.entries.forEach { range ->
                        val selected = pendingFilters.sizeRange == range
                        val label = if (range == SearchSizeRange.CUSTOM && selected &&
                            (pendingFilters.customMinSizeBytes != null || pendingFilters.customMaxSizeBytes != null)
                        ) {
                            val minMb = pendingFilters.customMinSizeBytes?.let { "${it / (1024L * 1024L)} MB" } ?: "0"
                            val maxMb = pendingFilters.customMaxSizeBytes?.let { "${it / (1024L * 1024L)} MB" } ?: "∞"
                            "$minMb – $maxMb"
                        } else {
                            range.label
                        }
                        FilterChipPill(
                            label = label,
                            selected = selected,
                            testTag = "fm_filter_sheet_size_${range.name}",
                            onClick = {
                                if (range == SearchSizeRange.CUSTOM) {
                                    showCustomSizeDialog = true
                                } else {
                                    pendingFilters = pendingFilters.copy(
                                        sizeRange = range,
                                        customMinSizeBytes = null,
                                        customMaxSizeBytes = null
                                    )
                                }
                            }
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

                // Location Scope
                FilterSectionHeader("Location")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    FilterChipPill(
                        label = "Everywhere",
                        selected = pendingFilters.locationScope == SearchLocationScope.EVERYWHERE,
                        testTag = "fm_filter_sheet_loc_everywhere",
                        onClick = {
                            pendingFilters = pendingFilters.copy(
                                locationScope = SearchLocationScope.EVERYWHERE,
                                locationPath = null,
                                locationLabel = "Everywhere"
                            )
                        }
                    )
                    FilterChipPill(
                        label = "Internal storage",
                        selected = pendingFilters.locationScope == SearchLocationScope.INTERNAL_STORAGE,
                        testTag = "fm_filter_sheet_loc_internal",
                        onClick = {
                            pendingFilters = pendingFilters.copy(
                                locationScope = SearchLocationScope.INTERNAL_STORAGE,
                                locationPath = repository.rootStorageDir.absolutePath,
                                locationLabel = "Internal storage"
                            )
                        }
                    )
                    volumes.forEach { vol ->
                        val selected = pendingFilters.locationScope == SearchLocationScope.VOLUME &&
                            pendingFilters.locationPath == vol.rootPath
                        FilterChipPill(
                            label = vol.label,
                            selected = selected,
                            testTag = "fm_filter_sheet_loc_vol_${vol.id}",
                            onClick = {
                                pendingFilters = pendingFilters.copy(
                                    locationScope = SearchLocationScope.VOLUME,
                                    locationPath = vol.rootPath,
                                    locationLabel = vol.label
                                )
                            }
                        )
                    }
                    FilterChipPill(
                        label = "Downloads",
                        selected = pendingFilters.locationScope == SearchLocationScope.DOWNLOADS,
                        testTag = "fm_filter_sheet_loc_downloads",
                        onClick = {
                            pendingFilters = pendingFilters.copy(
                                locationScope = SearchLocationScope.DOWNLOADS,
                                locationPath = repository.resolveDownloadsDir().absolutePath,
                                locationLabel = "Downloads"
                            )
                        }
                    )
                    FilterChipPill(
                        label = "WhatsApp",
                        selected = pendingFilters.locationScope == SearchLocationScope.WHATSAPP,
                        testTag = "fm_filter_sheet_loc_whatsapp",
                        onClick = {
                            pendingFilters = pendingFilters.copy(
                                locationScope = SearchLocationScope.WHATSAPP,
                                locationPath = repository.resolveWhatsAppDir().absolutePath,
                                locationLabel = "WhatsApp"
                            )
                        }
                    )
                    val customSelected = pendingFilters.locationScope == SearchLocationScope.CUSTOM_FOLDER
                    FilterChipPill(
                        label = if (customSelected) pendingFilters.locationLabel else "Choose folder…",
                        selected = customSelected,
                        testTag = "fm_filter_sheet_loc_custom",
                        onClick = { showFolderChooserDialog = true }
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

                // Hidden files toggle
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            pendingFilters = pendingFilters.copy(includeHidden = !pendingFilters.includeHidden)
                        }
                        .padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Show hidden files",
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Include dot-prefixed files & folders",
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                        )
                    }
                    Switch(
                        checked = pendingFilters.includeHidden,
                        onCheckedChange = {
                            pendingFilters = pendingFilters.copy(includeHidden = it)
                        },
                        modifier = Modifier.testTag("fm_filter_sheet_hidden_switch")
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

                // Sort
                FilterSectionHeader("Sort results by")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    SearchSortOption.entries.forEach { sort ->
                        val selected = pendingFilters.sort == sort
                        Surface(
                            onClick = { pendingFilters = pendingFilters.copy(sort = sort) },
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                            },
                            border = BorderStroke(
                                1.dp,
                                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                            ),
                            modifier = Modifier.testTag("fm_filter_sheet_sort_${sort.name}")
                        ) {
                            Text(
                                text = sort.label,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(0.38f)
                ) {
                    Text("Cancel")
                }
                Button(
                    onClick = { onApply(pendingFilters) },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(0.62f)
                        .testTag("fm_filter_sheet_apply")
                ) {
                    val countText = when {
                        isCountingMatches -> "Updating count…"
                        liveMatchCount != null -> {
                            val formatted = NumberFormat.getIntegerInstance().format(liveMatchCount)
                            if (liveMatchCount == 1) "Show 1 result" else "Show $formatted results"
                        }
                        else -> "Apply filters"
                    }
                    Text(countText, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    if (showCustomDateDialog) {
        val dateRangePickerState = rememberDateRangePickerState(
            initialSelectedStartDateMillis = pendingFilters.customDateFromMs,
            initialSelectedEndDateMillis = pendingFilters.customDateToMs
        )
        DatePickerDialog(
            onDismissRequest = { showCustomDateDialog = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        val start = dateRangePickerState.selectedStartDateMillis
                        val end = dateRangePickerState.selectedEndDateMillis ?: start
                        if (start != null) {
                            pendingFilters = pendingFilters.copy(
                                dateRange = SearchDateRange.CUSTOM,
                                customDateFromMs = start,
                                customDateToMs = end
                            )
                        }
                        showCustomDateDialog = false
                    },
                    enabled = dateRangePickerState.selectedStartDateMillis != null
                ) {
                    Text("Apply")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCustomDateDialog = false }) { Text("Cancel") }
            }
        ) {
            DateRangePicker(
                state = dateRangePickerState,
                modifier = Modifier.heightIn(max = 420.dp)
            )
        }
    }

    if (showCustomSizeDialog) {
        var minMbText by remember {
            mutableStateOf(
                pendingFilters.customMinSizeBytes?.let { (it / (1024L * 1024L)).toString() }.orEmpty()
            )
        }
        var maxMbText by remember {
            mutableStateOf(
                pendingFilters.customMaxSizeBytes?.let { (it / (1024L * 1024L)).toString() }.orEmpty()
            )
        }
        AlertDialog(
            onDismissRequest = { showCustomSizeDialog = false },
            title = { Text("Custom size range (MB)", fontWeight = FontWeight.SemiBold) },
            text = {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = minMbText,
                        onValueChange = { s -> minMbText = s.filter { it.isDigit() } },
                        label = { Text("Min MB") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = maxMbText,
                        onValueChange = { s -> maxMbText = s.filter { it.isDigit() } },
                        label = { Text("Max MB") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val minBytes = minMbText.toLongOrNull()?.let { it * 1024L * 1024L }
                        val maxBytes = maxMbText.toLongOrNull()?.let { it * 1024L * 1024L }
                        if (minBytes != null || maxBytes != null) {
                            val normalizedMax = if (minBytes != null && maxBytes != null && maxBytes < minBytes) {
                                minBytes
                            } else {
                                maxBytes
                            }
                            pendingFilters = pendingFilters.copy(
                                sizeRange = SearchSizeRange.CUSTOM,
                                customMinSizeBytes = minBytes,
                                customMaxSizeBytes = normalizedMax
                            )
                        }
                        showCustomSizeDialog = false
                    },
                    enabled = minMbText.isNotBlank() || maxMbText.isNotBlank()
                ) {
                    Text("Apply")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCustomSizeDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showFolderChooserDialog) {
        FolderDestinationPickerDialog(
            action = PendingFolderAction.Copy(emptyList()),
            repository = repository,
            onDismiss = { showFolderChooserDialog = false },
            onSelectDestination = { chosenDir ->
                showFolderChooserDialog = false
                pendingFilters = pendingFilters.copy(
                    locationScope = SearchLocationScope.CUSTOM_FOLDER,
                    locationPath = chosenDir.absolutePath,
                    locationLabel = chosenDir.name.ifBlank { "Folder" }
                )
            },
            confirmLabelOverride = "Select folder"
        )
    }
}

@Composable
private fun FilterSectionHeader(title: String) {
    Text(
        text = title,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.68f)
    )
}

@Composable
private fun FilterChipPill(
    label: String,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        },
        border = BorderStroke(
            1.dp,
            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
        ),
        modifier = Modifier.testTag(testTag)
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
        )
    }
}

@Composable
fun ArchiveExtractionProgressDialog(
    archiveName: String,
    progress: FileOperationProgress,
    onRunInBackground: () -> Unit,
    onCancel: () -> Unit
) {
    val isDark = MaterialTheme.colorScheme.background == ClaudeOnyx
    val cancelTint = if (isDark) Color(0xFFEF9A9A) else Color(0xFFC62828)
    val pct = progress.progressPercent.coerceIn(0, 100)
    val isCompress = progress.operationType == FileOperationType.COMPRESS

    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false
        )
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.68f)),
            shadowElevation = 8.dp,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("fm_extract_progress_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    val archiveExt = remember(archiveName) {
                        val lower = archiveName.lowercase()
                        when {
                            lower.endsWith(".tar.gz") -> "tar.gz"
                            lower.endsWith(".tar.xz") -> "tar.xz"
                            lower.endsWith(".tar.bz2") -> "tar.bz2"
                            else -> archiveName.substringAfterLast('.', "zip").ifBlank { "zip" }
                        }
                    }
                    RealisticFileIcon(
                        extension = archiveExt,
                        sizeDp = 44
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isCompress) "Compressing..." else "Extracting archive",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (archiveName.isNotBlank()) {
                            Text(
                                text = archiveName,
                                fontSize = 12.5.sp,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.68f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Text(
                    text = progress.currentFileName.ifBlank {
                        if (isCompress) "Preparing files…" else "Preparing archive entries…"
                    },
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                LinearProgressIndicator(
                    progress = { pct / 100f },
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(CircleShape)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (progress.totalBytes > 0L) {
                            com.example.data.filemanager.FileTransferExecutor.formatMbProgress(
                                progress.copiedBytes,
                                progress.totalBytes
                            )
                        } else {
                            "${progress.completedCount}/${progress.totalCount} items"
                        },
                        fontSize = 11.5.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.62f)
                    )
                    Text(
                        text = "$pct%",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = onCancel,
                        modifier = Modifier.testTag("fm_extract_cancel_btn")
                    ) {
                        Text(
                            text = "Cancel",
                            color = cancelTint,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    OutlinedButton(
                        onClick = onRunInBackground,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                        modifier = Modifier.testTag("fm_extract_background_btn")
                    ) {
                        Text("Run in background", fontSize = 12.5.sp)
                    }
                }
            }
        }
    }
}



