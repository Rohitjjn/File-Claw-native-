package com.example.ui.component

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ShortText
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.format.FileKind
import com.example.core.format.FormatRegistry
import com.example.core.io.EditCopyStorage
import com.example.data.RecentFileEntity
import com.example.ui.theme.LocalGlass
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.*
import java.util.zip.ZipFile

internal data class FormatInsight(
    val title: String,
    val detail: String,
    val icon: ImageVector
)

internal data class FilePropertyDetails(
    val md5: String,
    val sha256: String,
    val isWorkingCopy: Boolean,
    val originalSourceHint: String?,
    val insights: List<FormatInsight>
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilePropertiesBottomSheet(
    fileEntity: RecentFileEntity,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val glass = LocalGlass.current
    val file = remember(fileEntity.path) { File(fileEntity.path) }

    val spec = remember(fileEntity) {
        FormatRegistry.byExtension(fileEntity.extension)
            ?: FormatRegistry.byExtension(FormatRegistry.extensionOf(fileEntity.name))
    }
    val ext = remember(fileEntity) {
        fileEntity.extension.lowercase().ifEmpty { FormatRegistry.extensionOf(fileEntity.name) }
    }
    val mimeType = remember(spec) { spec?.mime ?: "application/octet-stream" }

    val formattedDate = remember(fileEntity.path, fileEntity.lastOpened) {
        val sdf = SimpleDateFormat("MMM dd, yyyy · HH:mm", Locale.getDefault())
        val stamp = if (file.exists()) file.lastModified() else fileEntity.lastOpened
        sdf.format(Date(stamp))
    }

    val parentFolderLabel = remember(fileEntity.path, fileEntity.parentZipPath) {
        if (fileEntity.parentZipPath != null) {
            File(fileEntity.parentZipPath).name
        } else {
            val parent = file.parentFile
            val grand = parent?.parentFile
            if (grand?.name == EditCopyStorage.ROOT_FOLDER_NAME) {
                "${grand.name} / ${parent.name}"
            } else {
                parent?.name?.ifBlank { "/" } ?: "Storage"
            }
        }
    }

    var details by remember(fileEntity.path) { mutableStateOf<FilePropertyDetails?>(null) }

    LaunchedEffect(fileEntity.path, fileEntity.size, ext) {
        details = null
        details = withContext(Dispatchers.IO) {
            computeFilePropertyDetails(context, file, fileEntity, ext, spec?.kind)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        dragHandle = {
            BottomSheetDefaults.DragHandle(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f))
        },
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        modifier = modifier.testTag("file_properties_bottom_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. Hero File Identity Card
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(16.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, glass.strokeEnd),
                        modifier = Modifier.size(54.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            FileIcon(
                                extension = ext,
                                size = 34,
                                isSample = fileEntity.isSample
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = fileEntity.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FileExtensionBadge(extension = ext.ifEmpty { "file" })
                            StatusPill(
                                label = if (file.canWrite()) "Read/Write" else "Read-only",
                                containerColor = MaterialTheme.colorScheme.surface,
                                contentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f)
                            )
                            if (details?.isWorkingCopy == true) {
                                StatusPill(
                                    label = "Working Copy",
                                    containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                    contentColor = MaterialTheme.colorScheme.primary
                                )
                            } else if (fileEntity.parentZipPath != null) {
                                StatusPill(
                                    label = "Inside Archive",
                                    containerColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.16f),
                                    contentColor = MaterialTheme.colorScheme.secondary
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = spec?.displayName ?: "${ext.uppercase().ifEmpty { "Binary" }} Document",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.62f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // 2. Primary Attributes Grid
            SectionLabel("OVERVIEW")
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MetricTile(
                    icon = Icons.Outlined.Storage,
                    label = "File Size",
                    value = formatFileSize(fileEntity.size),
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    icon = Icons.Outlined.Layers,
                    label = "Exact Bytes",
                    value = "%,d B".format(fileEntity.size),
                    modifier = Modifier.weight(1f)
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MetricTile(
                    icon = Icons.Outlined.Schedule,
                    label = "Modified",
                    value = formattedDate,
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    icon = Icons.Outlined.FolderOpen,
                    label = if (fileEntity.parentZipPath != null) "Parent Archive" else "Folder",
                    value = parentFolderLabel,
                    modifier = Modifier.weight(1f)
                )
            }

            // 3. Format-Specific Details (PDF pages, Image resolution, Text stats, ZIP summary, Working Copy source)
            val insights = details?.insights.orEmpty()
            if (insights.isNotEmpty()) {
                SectionLabel("FORMAT DETAILS")
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.38f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        insights.forEachIndexed { idx, insight ->
                            GroupedDetailRow(
                                icon = insight.icon,
                                title = insight.title,
                                content = insight.detail
                            )
                            if (idx < insights.lastIndex) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
                            }
                        }
                    }
                }
            }

            // 4. Storage & Technical Metadata
            SectionLabel("STORAGE & MIME")
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.38f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    GroupedDetailRow(
                        icon = Icons.Outlined.Category,
                        title = "MIME Type",
                        content = mimeType,
                        onCopy = { copyToClipboard(context, "MIME Type", mimeType) }
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
                    GroupedDetailRow(
                        icon = Icons.Outlined.Folder,
                        title = "Storage Path",
                        content = fileEntity.path,
                        isMono = true,
                        onCopy = { copyToClipboard(context, "File Path", fileEntity.path) }
                    )
                    details?.originalSourceHint?.let { origin ->
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
                        GroupedDetailRow(
                            icon = Icons.Outlined.Link,
                            title = "Original Source (Untouched)",
                            content = origin,
                            isMono = true,
                            onCopy = { copyToClipboard(context, "Source Path", origin) }
                        )
                    }
                }
            }

            // 5. Security & Integrity Checksums
            SectionLabel("INTEGRITY & CHECKSUMS")
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.38f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                val loaded = details
                if (loaded == null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 14.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = "Verifying MD5 and SHA-256 checksums...",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
                        )
                    }
                } else {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        GroupedDetailRow(
                            icon = Icons.Outlined.Fingerprint,
                            title = "MD5",
                            content = loaded.md5,
                            isMono = true,
                            onCopy = { copyToClipboard(context, "MD5 Hash", loaded.md5) }
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
                        GroupedDetailRow(
                            icon = Icons.Outlined.VerifiedUser,
                            title = "SHA-256",
                            content = loaded.sha256,
                            isMono = true,
                            onCopy = { copyToClipboard(context, "SHA-256 Hash", loaded.sha256) }
                        )
                    }
                }
            }

            // 6. Action Buttons
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = { copyToClipboard(context, "File Path", fileEntity.path) },
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Copy Path", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }

                Button(
                    onClick = onDismissRequest,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                ) {
                    Text("Done", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.8.sp,
        color = MaterialTheme.colorScheme.primary
    )
}

@Composable
private fun StatusPill(
    label: String,
    containerColor: Color,
    contentColor: Color
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = containerColor
    ) {
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            color = contentColor,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun MetricTile(
    icon: ImageVector,
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                modifier = Modifier.size(32.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    fontSize = 10.5.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.56f),
                    maxLines = 1
                )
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
    }
}

@Composable
private fun GroupedDetailRow(
    icon: ImageVector,
    title: String,
    content: String,
    isMono: Boolean = false,
    onCopy: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (onCopy != null) Modifier.clickable(onClick = onCopy) else Modifier
            )
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.58f)
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = content,
                fontSize = if (isMono) 11.5.sp else 13.sp,
                fontFamily = if (isMono) FontFamily.Monospace else FontFamily.Default,
                fontWeight = if (isMono) FontWeight.Normal else FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (onCopy != null) {
            IconButton(
                onClick = onCopy,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.ContentCopy,
                    contentDescription = "Copy $title",
                    tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

private fun computeFilePropertyDetails(
    context: Context,
    file: File,
    entity: RecentFileEntity,
    ext: String,
    kind: FileKind?
): FilePropertyDetails {
    val (md5, sha256) = if (file.exists() && file.isFile && file.length() < 100L * 1024 * 1024) {
        runCatching { calculateHash(file, "MD5") to calculateHash(file, "SHA-256") }
            .getOrElse { "Unavailable" to "Unavailable" }
    } else {
        "Skipped (>100 MB or virtual)" to "Skipped (>100 MB or virtual)"
    }

    val linkPrefs = context.getSharedPreferences("edit_copy_links", Context.MODE_PRIVATE)
    val canonical = runCatching { file.canonicalPath }.getOrElse { file.absolutePath }
    val isWorkingCopy = EditCopyStorage.isInsideManagedFolder(file, emptyList())
    val originHint = if (isWorkingCopy) {
        linkPrefs.getString("copy_origin:$canonical", null)
    } else {
        null
    }

    val insights = buildList {
        if (isWorkingCopy) {
            add(
                FormatInsight(
                    title = "Workspace Copy",
                    detail = "Managed editable copy inside ${EditCopyStorage.ROOT_FOLDER_NAME}; edits preserve your original file.",
                    icon = Icons.Outlined.EditNote
                )
            )
        }

        if (file.exists() && file.isFile) {
            when {
                ext == "pdf" || kind == FileKind.PDF -> {
                    val pages = runCatching {
                        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                            PdfRenderer(pfd).use { it.pageCount }
                        }
                    }.getOrNull()
                    if (pages != null) {
                        add(FormatInsight("Page Count", "$pages page${if (pages == 1) "" else "s"}", Icons.Outlined.Description))
                    }
                }
                kind == FileKind.IMAGE -> {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    runCatching { BitmapFactory.decodeFile(file.absolutePath, bounds) }
                    if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                        add(FormatInsight("Dimensions", "${bounds.outWidth} × ${bounds.outHeight} px", Icons.Outlined.Image))
                    }
                }
                ext in setOf("zip", "cbz", "jar", "apk", "aab") -> {
                    runCatching {
                        ZipFile(file).use { zip ->
                            var entryCount = 0
                            var folderCount = 0
                            var uncompressed = 0L
                            val entries = zip.entries()
                            while (entries.hasMoreElements() && (entryCount + folderCount) < 50_000) {
                                val entry = entries.nextElement()
                                if (entry.isDirectory) folderCount++ else {
                                    entryCount++
                                    if (entry.size > 0) uncompressed += entry.size
                                }
                            }
                            add(
                                FormatInsight(
                                    title = "Archive Contents",
                                    detail = "$entryCount files, $folderCount folders • ${formatFileSize(uncompressed)} uncompressed",
                                    icon = Icons.Outlined.FolderZip
                                )
                            )
                        }
                    }
                }
                ext in EditCopyStorage.MARKDOWN_EXTENSIONS ||
                    ext in EditCopyStorage.COPY_MANAGED_TEXT_EXTENSIONS ||
                    kind == FileKind.TEXT || kind == FileKind.MARKDOWN || kind == FileKind.HTML -> {
                    if (file.length() <= 10L * 1024 * 1024) {
                        runCatching {
                            val text = file.readText()
                            val lines = if (text.isEmpty()) 0 else text.count { it == '\n' } + 1
                            val words = Regex("""\S+""").findAll(text).count()
                            add(
                                FormatInsight(
                                    title = "Text Metrics",
                                    detail = "%,d lines • %,d words • %,d chars".format(lines, words, text.length),
                                    icon = Icons.AutoMirrored.Outlined.ShortText
                                )
                            )
                        }
                    }
                }
                ext in EditCopyStorage.FUTURE_WORD_EXTENSIONS -> {
                    val container = if (ext == "doc") "OLE2 / Word 97–2003 Container" else "OOXML Word Package"
                    add(FormatInsight("Document Format", container, Icons.Outlined.Description))
                }
            }
        }
        if (entity.parentZipPath != null && entity.zipEntryPath != null) {
            add(
                FormatInsight(
                    title = "Archive Entry Path",
                    detail = entity.zipEntryPath,
                    icon = Icons.Outlined.FolderZip
                )
            )
        }
    }

    return FilePropertyDetails(
        md5 = md5,
        sha256 = sha256,
        isWorkingCopy = isWorkingCopy,
        originalSourceHint = originHint,
        insights = insights
    )
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    val clip = ClipData.newPlainText(label, text)
    clipboard?.setPrimaryClip(clip)
    Toast.makeText(context, "$label copied to clipboard", Toast.LENGTH_SHORT).show()
}

private fun calculateHash(file: File, algorithm: String): String {
    val md = MessageDigest.getInstance(algorithm)
    FileInputStream(file).use { fis ->
        val buffer = ByteArray(8192)
        var read: Int
        while (fis.read(buffer).also { read = it } != -1) {
            md.update(buffer, 0, read)
        }
    }
    return md.digest().joinToString("") { "%02x".format(it) }
}
