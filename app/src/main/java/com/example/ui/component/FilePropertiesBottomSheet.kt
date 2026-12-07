package com.example.ui.component

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.core.format.FormatRegistry
import com.example.data.RecentFileEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Minimal bottom-sliding Properties overlay designed to remain contained within its parent container
 * (so inside minimized sidebar File Manager it stays strictly inside the 316.dp drawer).
 *
 * Surfaces strictly 5 details:
 * 1. File name
 * 2. Type
 * 3. Size
 * 4. Modified date & time
 * 5. Location (tap/icon to copy)
 */
@Composable
fun FilePropertiesOverlayPanel(
    fileEntity: RecentFileEntity,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    applyNavigationBarsPadding: Boolean = true
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val file = remember(fileEntity.path) { File(fileEntity.path) }

    val ext = remember(fileEntity) {
        fileEntity.extension.lowercase().ifEmpty { FormatRegistry.extensionOf(fileEntity.name) }
    }
    val spec = remember(fileEntity, ext) {
        FormatRegistry.byExtension(ext)
    }

    val typeLabel = remember(fileEntity.path, ext, spec) {
        if (file.isDirectory) {
            "Folder"
        } else {
            spec?.displayName ?: if (ext.isNotEmpty()) "${ext.uppercase()} File" else "File"
        }
    }

    val modifiedDateTime = remember(fileEntity.path, fileEntity.lastOpened) {
        val sdf = SimpleDateFormat("MMM d, yyyy · h:mm a", Locale.getDefault())
        val stamp = if (file.exists() && file.lastModified() > 0L) file.lastModified() else fileEntity.lastOpened
        sdf.format(Date(stamp))
    }

    val locationText = remember(fileEntity.path, fileEntity.parentZipPath) {
        if (fileEntity.parentZipPath != null) {
            val archiveName = File(fileEntity.parentZipPath).name
            val entry = fileEntity.zipEntryPath.orEmpty()
            if (entry.isNotEmpty()) "$archiveName / $entry" else archiveName
        } else {
            fileEntity.path
        }
    }

    var resolvedSizeBytes by remember(fileEntity.path, fileEntity.size) {
        mutableStateOf(
            if (file.exists() && file.isFile) file.length() else fileEntity.size
        )
    }

    LaunchedEffect(fileEntity.path) {
        if (file.exists() && file.isDirectory) {
            val dirBytes = withContext(Dispatchers.IO) {
                runCatching {
                    var sum = 0L
                    var scanned = 0
                    file.walkTopDown().maxDepth(4).forEach { node ->
                        if (scanned++ > 3000) return@forEach
                        if (node.isFile) sum += node.length()
                    }
                    sum
                }.getOrNull()
            }
            if (dirBytes != null) resolvedSizeBytes = dirBytes
        }
    }

    var visible by remember { mutableStateOf(false) }
    var isDismissing by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        visible = true
    }

    val dismissWithSlideDown: () -> Unit = {
        if (!isDismissing) {
            isDismissing = true
            visible = false
            scope.launch {
                delay(190)
                onDismissRequest()
            }
        }
    }

    BackHandler(enabled = true) {
        dismissWithSlideDown()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = if (visible) 0.34f else 0f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = dismissWithSlideDown
            ),
        contentAlignment = Alignment.BottomCenter
    ) {
        AnimatedVisibility(
            visible = visible,
            enter = slideInVertically(
                animationSpec = tween(240, easing = FastOutSlowInEasing),
                initialOffsetY = { it }
            ) + fadeIn(tween(180)),
            exit = slideOutVertically(
                animationSpec = tween(180, easing = FastOutSlowInEasing),
                targetOffsetY = { it }
            ) + fadeOut(tween(150))
        ) {
            var totalDragY by remember { mutableFloatStateOf(0f) }

            Surface(
                shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
                color = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface,
                shadowElevation = 12.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragEnd = {
                                if (totalDragY > 48f) dismissWithSlideDown()
                                totalDragY = 0f
                            },
                            onDragCancel = { totalDragY = 0f },
                            onVerticalDrag = { _, dragAmount ->
                                totalDragY += dragAmount
                            }
                        )
                    }
                    .testTag("file_properties_bottom_sheet")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (applyNavigationBarsPadding) Modifier.navigationBarsPadding() else Modifier)
                        .padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Bottom-sheet drag handle at top
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .width(36.dp)
                                .height(4.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.22f))
                        )
                    }

                    // 1. File Name header + Close
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (file.isDirectory) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Folder,
                                    contentDescription = "Folder",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        } else {
                            FileIcon(
                                extension = ext,
                                size = 36
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "File name",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.52f)
                            )
                            Text(
                                text = fileEntity.name,
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = dismissWithSlideDown,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("properties_close_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Close properties",
                                tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    // 2. Type, 3. Size, 4. Modified date & time, 5. Location
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        border = BorderStroke(0.9.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(9.dp)
                        ) {
                            PropertyKeyValueRow(
                                label = "Type",
                                value = typeLabel
                            )
                            HorizontalDivider(
                                thickness = 0.7.dp,
                                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                            )
                            PropertyKeyValueRow(
                                label = "Size",
                                value = formatFileSize(resolvedSizeBytes)
                            )
                            HorizontalDivider(
                                thickness = 0.7.dp,
                                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                            )
                            PropertyKeyValueRow(
                                label = "Modified",
                                value = modifiedDateTime
                            )
                            HorizontalDivider(
                                thickness = 0.7.dp,
                                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { copyToClipboard(context, "Location", locationText) }
                                    .padding(vertical = 2.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Location",
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = locationText,
                                        fontSize = 11.5.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.88f),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(
                                    onClick = { copyToClipboard(context, "Location", locationText) },
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.ContentCopy,
                                        contentDescription = "Copy location",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Full-window bottom-sliding Properties dialog used from preview viewers.
 */
@Composable
fun FilePropertiesBottomSheet(
    fileEntity: RecentFileEntity,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier
) {
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        FilePropertiesOverlayPanel(
            fileEntity = fileEntity,
            onDismissRequest = onDismissRequest,
            modifier = modifier,
            applyNavigationBarsPadding = true
        )
    }
}

@Composable
private fun PropertyKeyValueRow(
    label: String,
    value: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.58f)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    val clip = ClipData.newPlainText(label, text)
    clipboard?.setPrimaryClip(clip)
    Toast.makeText(context, "$label copied", Toast.LENGTH_SHORT).show()
}
