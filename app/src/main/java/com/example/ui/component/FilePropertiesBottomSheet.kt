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
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.example.core.format.FormatRegistry
import com.example.core.io.FolderSizeCalculator
import com.example.core.io.FolderSizeStats
import com.example.data.RecentFileEntity
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.text.NumberFormat

private sealed class HashDigestState {
    object Idle : HashDigestState()
    object Computing : HashDigestState()
    data class Ready(val digests: FileHashDigests) : HashDigestState()
    object Unavailable : HashDigestState()
}

/**
 * Grouped, scrollable Properties overlay contained within its parent bounds
 * (fits cleanly inside the 316.dp Home drawer as well as the full-screen preview dialog).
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

    val locationText = remember(fileEntity.path, fileEntity.parentZipPath) {
        if (fileEntity.parentZipPath != null) {
            val archiveName = File(fileEntity.parentZipPath).name
            val entry = fileEntity.zipEntryPath.orEmpty()
            if (entry.isNotEmpty()) "$archiveName / $entry" else archiveName
        } else {
            fileEntity.path
        }
    }

    val isDirectory = remember(fileEntity.path) { file.exists() && file.isDirectory }
    val isRegularFile = remember(fileEntity.path) { file.exists() && file.isFile }
    var resolvedSizeBytes by remember(fileEntity.path, fileEntity.size) {
        mutableStateOf(
            if (file.exists() && file.isFile) file.length() else fileEntity.size
        )
    }
    var folderStats by remember(fileEntity.path) { mutableStateOf<FolderSizeStats?>(null) }
    var metadata by remember(fileEntity.path) { mutableStateOf<FilePropertiesMetadata?>(null) }
    var digestState by remember(fileEntity.path) { mutableStateOf<HashDigestState>(HashDigestState.Idle) }

    var visible by remember { mutableStateOf(false) }
    var isDismissing by remember { mutableStateOf(false) }

    LaunchedEffect(fileEntity.path, isDismissing) {
        if (isDismissing) return@LaunchedEffect
        metadata = FilePropertiesMetadataHelper.loadMetadata(context, fileEntity)
        if (file.exists() && file.isDirectory) {
            FolderSizeCalculator.observeFolderSize(file).collect { stats ->
                folderStats = stats
                resolvedSizeBytes = stats.totalBytes
            }
        }
    }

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
            val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
            val sheetBg = if (isDark) MaterialTheme.colorScheme.surface else Color(0xFFFAF9F6)
            val sheetBorder = if (isDark) MaterialTheme.colorScheme.outline.copy(alpha = 0.4f) else Color(0xFFE6E4DF)
            val sheetContent = if (isDark) MaterialTheme.colorScheme.onSurface else Color(0xFF1C1B1F)

            Surface(
                shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                color = sheetBg,
                contentColor = sheetContent,
                shadowElevation = 14.dp,
                border = BorderStroke(1.dp, sheetBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
                    .testTag("file_properties_bottom_sheet")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 560.dp)
                        .then(if (applyNavigationBarsPadding) Modifier.navigationBarsPadding() else Modifier)
                        .padding(start = 16.dp, end = 14.dp, top = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Header: File name + close
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (isDirectory) {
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
                                text = "Properties · Long-press any value to copy",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.52f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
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

                    // Scrollable grouped sections
                    Column(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        val sizeDisplayText = remember(isDirectory, resolvedSizeBytes, folderStats, metadata) {
                            if (!isDirectory) {
                                FilePropertiesMetadataHelper.formatExactByteSize(
                                    metadata?.sizeBytes ?: resolvedSizeBytes
                                )
                            } else {
                                val stats = folderStats
                                when {
                                    stats == null -> "Calculating..."
                                    !stats.isComplete -> "Calculating... (${formatFileSize(stats.totalBytes)})"
                                    else -> {
                                        val nf = NumberFormat.getIntegerInstance()
                                        val fLabel = if (stats.fileCount == 1) "file" else "files"
                                        val dLabel = if (stats.folderCount == 1) "folder" else "folders"
                                        "${formatFileSize(stats.totalBytes)} (${nf.format(stats.fileCount)} $fLabel, ${nf.format(stats.folderCount)} $dLabel)"
                                    }
                                }
                            }
                        }

                        // 1. General section
                        PropertiesSectionBox(title = "General") {
                            PropertyKeyValueRow(
                                label = "Type",
                                value = typeLabel,
                                onCopy = { copyToClipboard(context, "Type", typeLabel) }
                            )
                            metadata?.mimeType?.let { mime ->
                                PropertiesRowDivider()
                                PropertyKeyValueRow(
                                    label = "MIME type",
                                    value = mime,
                                    onCopy = { copyToClipboard(context, "MIME type", mime) }
                                )
                            }
                            PropertiesRowDivider()
                            PropertyKeyValueRow(
                                label = "Size",
                                value = sizeDisplayText,
                                maxLines = 2,
                                onCopy = { copyToClipboard(context, "Size", sizeDisplayText) }
                            )
                            metadata?.sizeOnDiskBytes?.let { onDisk ->
                                val onDiskText = FilePropertiesMetadataHelper.formatExactByteSize(onDisk)
                                PropertiesRowDivider()
                                PropertyKeyValueRow(
                                    label = "Size on disk",
                                    value = onDiskText,
                                    maxLines = 2,
                                    onCopy = { copyToClipboard(context, "Size on disk", onDiskText) }
                                )
                            }
                            metadata?.createdAtMs?.let { created ->
                                val createdText = FilePropertiesMetadataHelper.formatDetailedTimestamp(created)
                                PropertiesRowDivider()
                                PropertyKeyValueRow(
                                    label = "Created",
                                    value = createdText,
                                    onCopy = { copyToClipboard(context, "Created", createdText) }
                                )
                            }
                            val modifiedText = remember(metadata, fileEntity.lastOpened) {
                                val stamp = metadata?.modifiedAtMs
                                    ?: if (file.exists() && file.lastModified() > 0L) file.lastModified() else fileEntity.lastOpened
                                FilePropertiesMetadataHelper.formatDetailedTimestamp(stamp)
                            }
                            PropertiesRowDivider()
                            PropertyKeyValueRow(
                                label = "Modified",
                                value = modifiedText,
                                onCopy = { copyToClipboard(context, "Modified", modifiedText) }
                            )
                        }

                        // 2. Media / Package section (shown only when rich metadata exists)
                        val loadedMeta = metadata
                        val hasMediaOrPackage = loadedMeta != null && (
                            (loadedMeta.imageWidth != null && loadedMeta.imageHeight != null) ||
                                loadedMeta.mediaDurationMs != null ||
                                loadedMeta.mediaResolution != null ||
                                loadedMeta.mediaCodec != null ||
                                loadedMeta.mediaBitrateKbps != null ||
                                loadedMeta.audioSampleRateHz != null ||
                                loadedMeta.apkPackageName != null
                            )
                        if (hasMediaOrPackage && loadedMeta != null) {
                            val sectionTitle = if (loadedMeta.apkPackageName != null) "Package" else "Media"
                            PropertiesSectionBox(title = sectionTitle) {
                                val rows = buildList {
                                    if (loadedMeta.imageWidth != null && loadedMeta.imageHeight != null) {
                                        add("Dimensions" to "${loadedMeta.imageWidth} × ${loadedMeta.imageHeight} px")
                                    }
                                    loadedMeta.mediaResolution?.let { add("Resolution" to it) }
                                    loadedMeta.mediaDurationMs?.let {
                                        add("Duration" to FilePropertiesMetadataHelper.formatDuration(it))
                                    }
                                    loadedMeta.mediaCodec?.let { add("Codec" to it) }
                                    loadedMeta.mediaBitrateKbps?.let { add("Bitrate" to "$it kbps") }
                                    loadedMeta.audioSampleRateHz?.let { add("Sample rate" to "$it Hz") }
                                    loadedMeta.apkPackageName?.let { add("Package ID" to it) }
                                    loadedMeta.apkVersionName?.let { ver ->
                                        val codeSuffix = loadedMeta.apkVersionCode?.let { " ($it)" }.orEmpty()
                                        add("Version" to "$ver$codeSuffix")
                                    }
                                }
                                rows.forEachIndexed { idx, (label, value) ->
                                    if (idx > 0) PropertiesRowDivider()
                                    PropertyKeyValueRow(
                                        label = label,
                                        value = value,
                                        maxLines = 2,
                                        onCopy = { copyToClipboard(context, label, value) }
                                    )
                                }
                            }
                        }

                        // 3. Location section
                        PropertiesSectionBox(title = "Location") {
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
                                        text = "Full path",
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = locationText,
                                        fontSize = 11.5.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f),
                                        maxLines = 4,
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

                        // 4. Integrity (Checksums) section for regular files
                        if (isRegularFile) {
                            PropertiesSectionBox(title = "Integrity") {
                                when (val currentDigest = digestState) {
                                    HashDigestState.Idle -> {
                                        OutlinedButton(
                                            onClick = {
                                                digestState = HashDigestState.Computing
                                                scope.launch {
                                                    val computed = FilePropertiesMetadataHelper.computeDigests(file)
                                                    digestState = if (computed != null) {
                                                        HashDigestState.Ready(computed)
                                                    } else {
                                                        HashDigestState.Unavailable
                                                    }
                                                }
                                            },
                                            shape = RoundedCornerShape(10.dp),
                                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("properties_compute_hashes_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.VerifiedUser,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = "Compute MD5 & SHA-256",
                                                fontSize = 12.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                    HashDigestState.Computing -> {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            CircularProgressIndicator(
                                                strokeWidth = 2.dp,
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Text(
                                                text = "Computing MD5 & SHA-256 checksums…",
                                                fontSize = 12.sp,
                                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f)
                                            )
                                        }
                                    }
                                    is HashDigestState.Ready -> {
                                        PropertyHashRow(
                                            label = "MD5",
                                            hashValue = currentDigest.digests.md5,
                                            onCopy = { copyToClipboard(context, "MD5", currentDigest.digests.md5) }
                                        )
                                        PropertiesRowDivider()
                                        PropertyHashRow(
                                            label = "SHA-256",
                                            hashValue = currentDigest.digests.sha256,
                                            onCopy = { copyToClipboard(context, "SHA-256", currentDigest.digests.sha256) }
                                        )
                                    }
                                    HashDigestState.Unavailable -> {
                                        Text(
                                            text = "Could not read file bytes to compute checksums.",
                                            fontSize = 12.sp,
                                            color = MaterialTheme.colorScheme.error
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
}

@Composable
private fun PropertiesSectionBox(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = title.uppercase(),
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.6.sp,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.52f),
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
            border = BorderStroke(0.9.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                content = content
            )
        }
    }
}

@Composable
private fun PropertiesRowDivider() {
    HorizontalDivider(
        thickness = 0.7.dp,
        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.32f)
    )
}

@Composable
fun ConfigureEdgeToEdgeBottomSheetWindow() {
    val view = LocalView.current
    SideEffect {
        val window = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
        WindowCompat.setDecorFitsSystemWindows(window, false)
        @Suppress("DEPRECATION")
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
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
        ConfigureEdgeToEdgeBottomSheetWindow()
        FilePropertiesOverlayPanel(
            fileEntity = fileEntity,
            onDismissRequest = onDismissRequest,
            modifier = modifier,
            applyNavigationBarsPadding = true
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PropertyKeyValueRow(
    label: String,
    value: String,
    maxLines: Int = 1,
    onCopy: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .combinedClickable(
                onClick = {},
                onLongClick = {
                    runCatching { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
                    onCopy()
                }
            )
            .padding(vertical = 2.dp),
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
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PropertyHashRow(
    label: String,
    hashValue: String,
    onCopy: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .combinedClickable(
                onClick = onCopy,
                onLongClick = {
                    runCatching { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
                    onCopy()
                }
            )
            .padding(vertical = 2.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = hashValue,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(
            onClick = onCopy,
            modifier = Modifier.size(36.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.ContentCopy,
                contentDescription = "Copy $label",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(15.dp)
            )
        }
    }
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    val clip = ClipData.newPlainText(label, text)
    clipboard?.setPrimaryClip(clip)
    Toast.makeText(context, "$label copied", Toast.LENGTH_SHORT).show()
}
