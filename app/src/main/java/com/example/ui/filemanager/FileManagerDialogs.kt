package com.example.ui.filemanager

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.RestoreFromTrash
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.FileProvider
import com.example.core.filemanager.FileManagerRepository
import com.example.data.RecentFileEntity
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

sealed interface PendingFolderAction {
    data class Copy(val files: List<File>) : PendingFolderAction
    data class Move(val files: List<File>) : PendingFolderAction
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
    selectedCount: Int,
    canShare: Boolean,
    inTrash: Boolean,
    inSafe: Boolean,
    onShare: () -> Unit,
    onCopy: () -> Unit,
    onMove: () -> Unit,
    onMoveToSafe: () -> Unit,
    onRestore: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 4.dp,
        shadowElevation = 6.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
        shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .testTag("fm_batch_action_bar")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
            ) {
                Text(
                    text = "$selectedCount",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                )
            }
            if (inTrash || inSafe) {
                BatchActionButton(
                    icon = Icons.Outlined.RestoreFromTrash,
                    label = "Restore",
                    tint = MaterialTheme.colorScheme.primary,
                    onClick = onRestore
                )
                BatchActionButton(
                    icon = Icons.Outlined.DeleteOutline,
                    label = "Delete",
                    tint = Color(0xFFC62828),
                    onClick = onDelete
                )
            } else {
                BatchActionButton(
                    icon = Icons.Outlined.ContentCopy,
                    label = "Copy",
                    tint = MaterialTheme.colorScheme.onSurface,
                    onClick = onCopy
                )
                BatchActionButton(
                    icon = Icons.AutoMirrored.Outlined.DriveFileMove,
                    label = "Move",
                    tint = MaterialTheme.colorScheme.onSurface,
                    onClick = onMove
                )
                if (canShare) {
                    BatchActionButton(
                        icon = Icons.Outlined.Share,
                        label = "Share",
                        tint = MaterialTheme.colorScheme.onSurface,
                        onClick = onShare
                    )
                }
                BatchActionButton(
                    icon = Icons.Outlined.Lock,
                    label = "Safe",
                    tint = MaterialTheme.colorScheme.primary,
                    onClick = onMoveToSafe
                )
                BatchActionButton(
                    icon = Icons.Outlined.DeleteOutline,
                    label = "Delete",
                    tint = Color(0xFFC62828),
                    onClick = onDelete
                )
            }
        }
    }
}

@Composable
private fun BatchActionButton(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        Icon(imageVector = icon, contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = tint,
            maxLines = 1
        )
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

@Composable
fun DeleteConfirmDialog(
    itemCount: Int,
    alreadyInTrashOrSafe: Boolean,
    onDismiss: () -> Unit,
    onMoveToTrash: () -> Unit,
    onDeletePermanently: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (alreadyInTrashOrSafe) "Delete permanently?" else "Delete $itemCount ${if (itemCount == 1) "item" else "items"}?",
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Text(
                if (alreadyInTrashOrSafe) {
                    "This action cannot be undone. Selected items will be removed permanently."
                } else {
                    "Move to Recently deleted so you can restore later, or delete permanently."
                },
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f)
            )
        },
        confirmButton = {
            if (alreadyInTrashOrSafe) {
                Button(
                    onClick = onDeletePermanently,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFC62828))
                ) {
                    Text("Delete forever")
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onDeletePermanently) {
                        Text("Forever", color = Color(0xFFC62828))
                    }
                    Button(onClick = onMoveToTrash) {
                        Text("Move to Trash")
                    }
                }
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
    onSelectDestination: (File) -> Unit
) {
    val root = remember { repository.rootStorageDir }
    val quickRoots = remember {
        listOf(
            "Internal Storage" to root,
            "Downloads" to repository.resolveDownloadsDir(),
            "Documents" to File(root, "Documents"),
            "Pictures" to File(root, "Pictures")
        ).filter { it.second.exists() && it.second.isDirectory }
    }

    var currentDir by remember { mutableStateOf(root) }
    var folders by remember { mutableStateOf<List<File>>(emptyList()) }
    var refreshTick by remember { mutableIntStateOf(0) }
    var showCreateFolder by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(currentDir.absolutePath, refreshTick) {
        folders = repository.listDirectory(currentDir, FileSortOption.NAME_ASC).filter { it.isDirectory }
    }

    val verb = when (action) {
        is PendingFolderAction.Copy -> "Copy here"
        is PendingFolderAction.Move -> "Move here"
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
                        Text(
                            text = if (currentDir.absolutePath == root.absolutePath) "Internal Storage" else currentDir.name,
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

                if (folders.isEmpty()) {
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
                                "No subfolders here"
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
                        items(folders, key = { it.absolutePath }) { folder ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { currentDir = folder }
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
                                    text = folder.name,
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
