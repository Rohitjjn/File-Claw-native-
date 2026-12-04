package com.example.ui.component

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.widget.Toast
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
import androidx.compose.material.icons.outlined.FolderOpen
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
import com.example.core.format.FileKind
import com.example.core.format.FormatRegistry
import com.example.core.io.EditCopyStorage
import com.example.data.RecentFileEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipFile

internal data class MinimalFileMeta(
    val primaryFactLabel: String,
    val primaryFactValue: String,
    val isWorkingCopy: Boolean,
    val computedSizeBytes: Long? = null
)

/**
 * Minimalistic, Claude-styled top-to-bottom sliding File Properties bar.
 * Surfaces only essential identity, size, modified date, key format metric, and copyable path.
 */
@Composable
fun FilePropertiesBottomSheet(
    fileEntity: RecentFileEntity,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val file = remember(fileEntity.path) { File(fileEntity.path) }

    val spec = remember(fileEntity) {
        FormatRegistry.byExtension(fileEntity.extension)
            ?: FormatRegistry.byExtension(FormatRegistry.extensionOf(fileEntity.name))
    }
    val ext = remember(fileEntity) {
        fileEntity.extension.lowercase().ifEmpty { FormatRegistry.extensionOf(fileEntity.name) }
    }

    val formattedDate = remember(fileEntity.path, fileEntity.lastOpened) {
        val sdf = SimpleDateFormat("MMM d, yyyy", Locale.getDefault())
        val stamp = if (file.exists()) file.lastModified() else fileEntity.lastOpened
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

    var meta by remember(fileEntity.path) {
        mutableStateOf(
            MinimalFileMeta(
                primaryFactLabel = "Format",
                primaryFactValue = ext.uppercase().ifEmpty { "FILE" },
                isWorkingCopy = EditCopyStorage.isInsideManagedFolder(file, emptyList())
            )
        )
    }

    LaunchedEffect(fileEntity.path, ext) {
        meta = withContext(Dispatchers.IO) {
            loadMinimalFileMeta(file, fileEntity, ext, spec?.kind)
        }
    }

    var visible by remember { mutableStateOf(false) }
    var isDismissing by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        visible = true
    }

    val dismissWithSlideUp: () -> Unit = {
        if (!isDismissing) {
            isDismissing = true
            visible = false
            scope.launch {
                delay(190)
                onDismissRequest()
            }
        }
    }

    Dialog(
        onDismissRequest = dismissWithSlideUp,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = if (visible) 0.34f else 0f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = dismissWithSlideUp
                ),
            contentAlignment = Alignment.TopCenter
        ) {
            AnimatedVisibility(
                visible = visible,
                enter = slideInVertically(
                    animationSpec = tween(250, easing = FastOutSlowInEasing),
                    initialOffsetY = { -it }
                ) + fadeIn(tween(200)),
                exit = slideOutVertically(
                    animationSpec = tween(180, easing = FastOutSlowInEasing),
                    targetOffsetY = { -it }
                ) + fadeOut(tween(160))
            ) {
                var totalDragY by remember { mutableFloatStateOf(0f) }

                Surface(
                    shape = RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp),
                    color = MaterialTheme.colorScheme.surface,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    shadowElevation = 10.dp,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)),
                    modifier = modifier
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
                                    if (totalDragY < -48f) dismissWithSlideUp()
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
                            .statusBarsPadding()
                            .padding(start = 20.dp, end = 16.dp, top = 12.dp, bottom = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // Header row: Realistic Icon + File Name + Status + Close
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (file.isDirectory) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Folder,
                                        contentDescription = "Folder",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            } else {
                                FileIcon(
                                    extension = ext,
                                    size = 38,
                                    isSample = fileEntity.isSample
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = fileEntity.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(modifier = Modifier.height(3.dp))
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = if (file.isDirectory) {
                                            "Folder"
                                        } else {
                                            spec?.displayName ?: "${ext.uppercase().ifEmpty { "File" }} Document"
                                        },
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.62f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (meta.isWorkingCopy) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                        ) {
                                            Text(
                                                text = "Working Copy",
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                            )
                                        }
                                    } else if (fileEntity.parentZipPath != null) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.14f)
                                        ) {
                                            Text(
                                                text = "Archive",
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.secondary,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            IconButton(
                                onClick = dismissWithSlideUp,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("properties_close_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Close properties",
                                    tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        // Minimal 3-column essentials strip
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                MinimalMetricColumn(
                                    label = "Size",
                                    value = formatFileSize(meta.computedSizeBytes ?: fileEntity.size),
                                    modifier = Modifier.weight(1f)
                                )
                                Box(
                                    modifier = Modifier
                                        .width(1.dp)
                                        .height(26.dp)
                                        .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
                                )
                                MinimalMetricColumn(
                                    label = "Modified",
                                    value = formattedDate,
                                    modifier = Modifier
                                        .weight(1.2f)
                                        .padding(horizontal = 12.dp)
                                )
                                Box(
                                    modifier = Modifier
                                        .width(1.dp)
                                        .height(26.dp)
                                        .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
                                )
                                MinimalMetricColumn(
                                    label = meta.primaryFactLabel,
                                    value = meta.primaryFactValue,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(start = 12.dp)
                                )
                            }
                        }

                        // Compact copyable Location / Path row
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { copyToClipboard(context, "Path", locationText) }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.FolderOpen,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (fileEntity.parentZipPath != null) "Archive Path" else "Location",
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
                                    )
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
                                    onClick = { copyToClipboard(context, "Path", locationText) },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.ContentCopy,
                                        contentDescription = "Copy path",
                                        tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }

                        // Top-down bar handle pill (swipe up to dismiss)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 2.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(36.dp)
                                    .height(4.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.2f))
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MinimalMetricColumn(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
            maxLines = 1
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun loadMinimalFileMeta(
    file: File,
    entity: RecentFileEntity,
    ext: String,
    kind: FileKind?
): MinimalFileMeta {
    val isWorkingCopy = EditCopyStorage.isInsideManagedFolder(file, emptyList())
    var factLabel = "Format"
    var factValue = ext.uppercase().ifEmpty { "FILE" }
    var computedSize: Long? = null

    if (file.exists() && file.isDirectory) {
        val children = file.listFiles()?.filter { !it.name.startsWith(".") }.orEmpty()
        factLabel = "Contains"
        factValue = "${children.size} ${if (children.size == 1) "item" else "items"}"
        computedSize = runCatching {
            var sum = 0L
            var scanned = 0
            file.walkTopDown().maxDepth(4).forEach { node ->
                if (scanned++ > 4000) return@forEach
                if (node.isFile) sum += node.length()
            }
            sum
        }.getOrNull()
    } else if (file.exists() && file.isFile) {
        when {
            ext == "pdf" || kind == FileKind.PDF -> {
                val pages = runCatching {
                    ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                        PdfRenderer(pfd).use { it.pageCount }
                    }
                }.getOrNull()
                if (pages != null) {
                    factLabel = "Pages"
                    factValue = "$pages ${if (pages == 1) "page" else "pages"}"
                }
            }
            kind == FileKind.IMAGE -> {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                runCatching { BitmapFactory.decodeFile(file.absolutePath, bounds) }
                if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                    factLabel = "Resolution"
                    factValue = "${bounds.outWidth}×${bounds.outHeight}"
                }
            }
            ext in setOf("zip", "cbz", "jar", "apk", "aab") -> {
                val count = runCatching {
                    ZipFile(file).use { zip ->
                        var files = 0
                        val entries = zip.entries()
                        while (entries.hasMoreElements() && files < 50_000) {
                            if (!entries.nextElement().isDirectory) files++
                        }
                        files
                    }
                }.getOrNull()
                if (count != null) {
                    factLabel = "Items"
                    factValue = "$count ${if (count == 1) "file" else "files"}"
                }
            }
            ext in EditCopyStorage.MARKDOWN_EXTENSIONS ||
                ext in EditCopyStorage.COPY_MANAGED_TEXT_EXTENSIONS ||
                kind == FileKind.TEXT || kind == FileKind.MARKDOWN -> {
                if (file.length() <= 5L * 1024 * 1024) {
                    val lines = runCatching {
                        val text = file.readText()
                        if (text.isEmpty()) 0 else text.count { it == '\n' } + 1
                    }.getOrNull()
                    if (lines != null) {
                        factLabel = "Lines"
                        factValue = "%,d".format(lines)
                    }
                }
            }
        }
    }

    return MinimalFileMeta(
        primaryFactLabel = factLabel,
        primaryFactValue = factValue,
        isWorkingCopy = isWorkingCopy,
        computedSizeBytes = computedSize
    )
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    val clip = ClipData.newPlainText(label, text)
    clipboard?.setPrimaryClip(clip)
    Toast.makeText(context, "$label copied", Toast.LENGTH_SHORT).show()
}
