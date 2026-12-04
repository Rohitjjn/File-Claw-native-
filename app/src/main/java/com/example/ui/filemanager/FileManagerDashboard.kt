package com.example.ui.filemanager

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.ui.theme.ClaudeOnyx
import java.util.Locale

private data class CategoryTileSpec(
    val category: FileManagerCategory,
    val subtitle: String,
    val count: Int,
    val icon: ImageVector,
    val lightBg: Color,
    val lightFg: Color,
    val darkBg: Color,
    val darkFg: Color,
    val testTag: String
)

private data class QuickDestinationSpec(
    val label: String,
    val subtitle: String,
    val badge: String?,
    val icon: ImageVector,
    val lightBg: Color,
    val lightFg: Color,
    val darkBg: Color,
    val darkFg: Color,
    val testTag: String,
    val onClick: () -> Unit
)

@Composable
fun FileManagerDashboard(
    storageStats: DeviceStorageStats,
    storageBreakdown: StorageBreakdown,
    counts: CategoryCounts,
    isLoadingCounts: Boolean,
    isMaximized: Boolean,
    hasMediaPermission: Boolean,
    hasFullFileAccess: Boolean,
    onRequestMediaPermission: () -> Unit,
    onRequestAllFilesAccess: () -> Unit,
    onOpenCategory: (FileManagerCategory) -> Unit,
    onOpenWhatsApp: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenBluetooth: () -> Unit,
    onOpenPrivateSafe: () -> Unit,
    onOpenTrash: () -> Unit,
    onOpenInternalStorage: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = MaterialTheme.colorScheme.background == ClaudeOnyx
    var showStorageDetailsDialog by remember { mutableStateOf(false) }

    val categories = listOf(
        CategoryTileSpec(
            category = FileManagerCategory.PHOTOS,
            subtitle = "Albums",
            count = counts.photos,
            icon = Icons.Filled.Image,
            lightBg = Color(0xFFE7EFF6),
            lightFg = Color(0xFF3E6F91),
            darkBg = Color(0xFF1E2E3A),
            darkFg = Color(0xFF7CB2D6),
            testTag = "fm_category_photos"
        ),
        CategoryTileSpec(
            category = FileManagerCategory.VIDEOS,
            subtitle = "Clips",
            count = counts.videos,
            icon = Icons.Filled.Videocam,
            lightBg = Color(0xFFEFEBF7),
            lightFg = Color(0xFF7565A3),
            darkBg = Color(0xFF2B253A),
            darkFg = Color(0xFFB5A8DE),
            testTag = "fm_category_videos"
        ),
        CategoryTileSpec(
            category = FileManagerCategory.AUDIO,
            subtitle = "Tracks",
            count = counts.audio,
            icon = Icons.Filled.MusicNote,
            lightBg = Color(0xFFF6EAE4),
            lightFg = Color(0xFFCC785C),
            darkBg = Color(0xFF3A241D),
            darkFg = Color(0xFFE38E72),
            testTag = "fm_category_audio"
        ),
        CategoryTileSpec(
            category = FileManagerCategory.DOCUMENTS,
            subtitle = "PDF & Docs",
            count = counts.documents,
            icon = Icons.Filled.Description,
            lightBg = Color(0xFFFDF2E4),
            lightFg = Color(0xFFB87A2B),
            darkBg = Color(0xFF362A1B),
            darkFg = Color(0xFFE8B064),
            testTag = "fm_category_documents"
        ),
        CategoryTileSpec(
            category = FileManagerCategory.APKS,
            subtitle = "Installers",
            count = counts.apks,
            icon = Icons.Filled.Android,
            lightBg = Color(0xFFE7F1EC),
            lightFg = Color(0xFF497A62),
            darkBg = Color(0xFF1D3228),
            darkFg = Color(0xFF80B89C),
            testTag = "fm_category_apks"
        ),
        CategoryTileSpec(
            category = FileManagerCategory.ARCHIVES,
            subtitle = "ZIP & RAR",
            count = counts.archives,
            icon = Icons.Filled.FolderZip,
            lightBg = Color(0xFFF0EAE0),
            lightFg = Color(0xFF826442),
            darkBg = Color(0xFF30291F),
            darkFg = Color(0xFFC1A682),
            testTag = "fm_category_archives"
        )
    )

    val quickDestinations = listOf(
        QuickDestinationSpec(
            label = "WhatsApp",
            subtitle = "Shared media, voice & docs",
            badge = null,
            icon = Icons.Outlined.ChatBubbleOutline,
            lightBg = Color(0xFFE8F5E9),
            lightFg = Color(0xFF3D9A43),
            darkBg = Color(0xFF1E3321),
            darkFg = Color(0xFF72C976),
            testTag = "fm_pill_whatsapp",
            onClick = onOpenWhatsApp
        ),
        QuickDestinationSpec(
            label = "Bluetooth",
            subtitle = "Received transfers",
            badge = null,
            icon = Icons.Outlined.Bluetooth,
            lightBg = Color(0xFFE3F2FD),
            lightFg = Color(0xFF1E88E5),
            darkBg = Color(0xFF1C2D3D),
            darkFg = Color(0xFF64B5F6),
            testTag = "fm_pill_bluetooth",
            onClick = onOpenBluetooth
        ),
        QuickDestinationSpec(
            label = "Download",
            subtitle = "Saved downloads & documents",
            badge = null,
            icon = Icons.Outlined.Download,
            lightBg = Color(0xFFF4EAE6),
            lightFg = Color(0xFFCC785C),
            darkBg = Color(0xFF38241E),
            darkFg = Color(0xFFE38E72),
            testTag = "fm_pill_downloads",
            onClick = onOpenDownloads
        ),
        QuickDestinationSpec(
            label = "Trash",
            subtitle = if (counts.trash > 0) "${counts.trash} deleted ${if (counts.trash == 1) "item" else "items"}" else "Recently deleted items",
            badge = if (counts.trash > 0) counts.trash.toString() else null,
            icon = Icons.Outlined.DeleteOutline,
            lightBg = Color(0xFFF2F0EC),
            lightFg = Color(0xFF6E6A63),
            darkBg = Color(0xFF2D2B27),
            darkFg = Color(0xFFABA79E),
            testTag = "fm_pill_trash",
            onClick = onOpenTrash
        )
    )

    val totalLibraryCount = counts.photos + counts.videos + counts.audio +
        counts.documents + counts.apks + counts.archives

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (isMaximized) {
                        Modifier
                            .widthIn(max = 680.dp)
                            .align(Alignment.TopCenter)
                            .padding(horizontal = 18.dp, vertical = 8.dp)
                            .navigationBarsPadding()
                    } else {
                        Modifier.padding(horizontal = 2.dp, vertical = 2.dp)
                    }
                ),
            verticalArrangement = Arrangement.spacedBy(if (isMaximized) 12.dp else 8.dp)
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(if (isMaximized) 14.dp else 9.dp)
            ) {
                if (!hasMediaPermission || !hasFullFileAccess) {
                    CompactStoragePermissionStrip(
                        hasMediaPermission = hasMediaPermission,
                        hasFullFileAccess = hasFullFileAccess,
                        isMaximized = isMaximized,
                        onGrantMedia = onRequestMediaPermission,
                        onGrantAllFiles = onRequestAllFilesAccess
                    )
                }

                // 1. Anthropic-styled Library Showcase wrapping all 6 Categories
                val containerBgBrush = Brush.linearGradient(
                    colors = if (isDark) {
                        listOf(Color(0xFF2A211C), Color(0xFF231D1A))
                    } else {
                        listOf(Color(0xFFFBF3EE), Color(0xFFF6ECE5))
                    }
                )

                Surface(
                    shape = RoundedCornerShape(if (isMaximized) 22.dp else 18.dp),
                    color = Color.Transparent,
                    border = BorderStroke(
                        width = 1.25.dp,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = if (isDark) 0.42f else 0.36f)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(if (isMaximized) 22.dp else 18.dp))
                        .background(containerBgBrush)
                        .testTag("fm_categories_orange_box")
                ) {
                    val gap = if (isMaximized) 10.dp else 7.dp
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                horizontal = if (isMaximized) 12.dp else 8.dp,
                                vertical = if (isMaximized) 12.dp else 8.dp
                            ),
                        verticalArrangement = Arrangement.spacedBy(gap)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary)
                                )
                                Text(
                                    text = "Library",
                                    fontFamily = FontFamily.Serif,
                                    fontSize = if (isMaximized) 15.sp else 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                                border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f))
                            ) {
                                Text(
                                    text = if (isLoadingCounts && totalLibraryCount == 0) "Scanning…" else "$totalLibraryCount files",
                                    fontSize = if (isMaximized) 11.sp else 9.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(
                                        horizontal = if (isMaximized) 9.dp else 7.dp,
                                        vertical = 2.dp
                                    )
                                )
                            }
                        }

                        categories.chunked(3).forEach { rowSpecs ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(gap)
                            ) {
                                rowSpecs.forEach { spec ->
                                    CategoryGridCard(
                                        spec = spec,
                                        isDark = isDark,
                                        isLoadingCounts = isLoadingCounts,
                                        compact = !isMaximized,
                                        onClick = { onOpenCategory(spec.category) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }

                // 2. Quick Destinations: Top-to-Bottom Vertical List when Maximized, compact 2x2 pills in Sidebar
                if (isMaximized) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.62f)),
                        shadowElevation = 0.5.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("fm_vertical_quick_list")
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            quickDestinations.forEachIndexed { index, item ->
                                VerticalQuickOptionRow(
                                    item = item,
                                    isDark = isDark
                                )
                                if (index < quickDestinations.lastIndex) {
                                    HorizontalDivider(
                                        thickness = 0.75.dp,
                                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.42f),
                                        modifier = Modifier.padding(start = 60.dp, end = 14.dp)
                                    )
                                }
                            }
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        quickDestinations.chunked(2).forEach { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                pair.forEach { shortcut ->
                                    RoundedQuickOptionPill(
                                        item = shortcut,
                                        isDark = isDark,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 3. Interactive Bottom Device Storage Dashboard (Folders + Storage Details + Safe)
            InteractiveStorageDashboardCard(
                stats = storageStats,
                breakdown = storageBreakdown,
                safeCount = counts.safe,
                isDark = isDark,
                compact = !isMaximized,
                onOpenInternalStorage = onOpenInternalStorage,
                onOpenStorageDetails = { showStorageDetailsDialog = true },
                onOpenPrivateSafe = onOpenPrivateSafe
            )
        }
    }

    if (showStorageDetailsDialog) {
        StorageDetailsDialog(
            stats = storageStats,
            breakdown = storageBreakdown,
            counts = counts,
            isDark = isDark,
            onDismiss = { showStorageDetailsDialog = false },
            onOpenCategory = { cat ->
                showStorageDetailsDialog = false
                onOpenCategory(cat)
            },
            onOpenTrash = {
                showStorageDetailsDialog = false
                onOpenTrash()
            },
            onOpenInternalStorage = {
                showStorageDetailsDialog = false
                onOpenInternalStorage()
            },
            onOpenPrivateSafe = {
                showStorageDetailsDialog = false
                onOpenPrivateSafe()
            }
        )
    }
}

@Composable
private fun CategoryGridCard(
    spec: CategoryTileSpec,
    isDark: Boolean,
    isLoadingCounts: Boolean,
    compact: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val fg = if (isDark) spec.darkFg else spec.lightFg
    val bg = if (isDark) spec.darkBg else spec.lightBg
    val countText = if (isLoadingCounts && spec.count == 0) "…" else spec.count.toString()

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(if (compact) 13.dp else 16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 0.9.dp,
            color = fg.copy(alpha = if (isDark) 0.25f else 0.18f)
        ),
        shadowElevation = if (compact) 0.5.dp else 1.dp,
        modifier = modifier
            .heightIn(min = if (compact) 72.dp else 94.dp)
            .testTag(spec.testTag)
    ) {
        if (compact) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 7.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(bg),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = spec.icon,
                        contentDescription = spec.category.title,
                        tint = fg,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = spec.category.title,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = countText,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.56f),
                    maxLines = 1
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 11.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(11.dp),
                        color = bg,
                        border = BorderStroke(0.75.dp, fg.copy(alpha = 0.24f)),
                        modifier = Modifier.size(36.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = spec.icon,
                                contentDescription = spec.category.title,
                                tint = fg,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }

                    Text(
                        text = countText,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1
                    )
                }

                Spacer(modifier = Modifier.height(9.dp))

                Column {
                    Text(
                        text = spec.category.title,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = spec.subtitle,
                        fontSize = 10.5.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.54f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun VerticalQuickOptionRow(
    item: QuickDestinationSpec,
    isDark: Boolean
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClick = item.onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag(item.testTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(if (isDark) item.darkBg else item.lightBg),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = item.icon,
                contentDescription = item.label,
                tint = if (isDark) item.darkFg else item.lightFg,
                modifier = Modifier.size(19.dp)
            )
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.label,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = item.subtitle,
                fontSize = 11.5.sp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (item.badge != null) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                modifier = Modifier.padding(end = 6.dp)
            ) {
                Text(
                    text = item.badge,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                )
            }
        }

        Icon(
            imageVector = Icons.Default.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.34f),
            modifier = Modifier.size(19.dp)
        )
    }
}

@Composable
private fun RoundedQuickOptionPill(
    item: QuickDestinationSpec,
    isDark: Boolean,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = item.onClick,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)),
        shadowElevation = 0.5.dp,
        modifier = modifier
            .heightIn(min = 38.dp)
            .testTag(item.testTag)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(if (isDark) item.darkBg else item.lightBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = item.icon,
                    contentDescription = null,
                    tint = if (isDark) item.darkFg else item.lightFg,
                    modifier = Modifier.size(13.dp)
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = item.label,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
            if (item.badge != null) {
                Spacer(modifier = Modifier.width(4.dp))
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                ) {
                    Text(
                        text = item.badge,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun InteractiveStorageDashboardCard(
    stats: DeviceStorageStats,
    breakdown: StorageBreakdown,
    safeCount: Int,
    isDark: Boolean,
    compact: Boolean,
    onOpenInternalStorage: () -> Unit,
    onOpenStorageDetails: () -> Unit,
    onOpenPrivateSafe: () -> Unit,
    modifier: Modifier = Modifier
) {
    val animatedFraction by animateFloatAsState(
        targetValue = stats.usedFraction.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 480, easing = FastOutSlowInEasing),
        label = "storage_bar_fill"
    )
    val totalSafe = stats.totalBytes.coerceAtLeast(1L).toDouble()
    val photosFrac = (breakdown.photosBytes / totalSafe).toFloat().coerceIn(0f, 0.45f)
    val videosFrac = (breakdown.videosBytes / totalSafe).toFloat().coerceIn(0f, 0.45f)
    val docsFrac = (breakdown.docsAndOtherBytes / totalSafe).toFloat().coerceIn(0f, 0.45f)
    val usedFrac = animatedFraction.coerceAtLeast(0.03f)

    Surface(
        shape = RoundedCornerShape(if (compact) 18.dp else 22.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)),
        shadowElevation = 1.dp,
        modifier = modifier
            .fillMaxWidth()
            .testTag("fm_storage_dashboard")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenInternalStorage)
                .padding(if (compact) 11.dp else 16.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 11.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Device Storage",
                        fontSize = if (compact) 13.sp else 15.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "${formatStorageGb(stats.freeBytes)} free",
                        fontSize = if (compact) 10.5.sp else 12.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.56f)
                    )
                }

                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = formatStorageGb(stats.usedBytes),
                        fontFamily = FontFamily.SansSerif,
                        fontSize = if (compact) 18.sp else 24.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.5).sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        text = "/ ${formatStorageGb(stats.totalBytes)}",
                        fontSize = if (compact) 10.5.sp else 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                        modifier = Modifier.padding(bottom = 2.dp)
                    )
                }
            }

            // Multi-segment Interactive Progress Bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (compact) 8.dp else 11.dp)
                    .clip(CircleShape)
                    .background(if (isDark) Color(0xFF33302B) else Color(0xFFF0EBE1))
            ) {
                Row(modifier = Modifier.fillMaxWidth(usedFrac).fillMaxHeight()) {
                    if (photosFrac > 0.01f) {
                        Box(
                            modifier = Modifier
                                .weight(photosFrac)
                                .fillMaxHeight()
                                .background(Color(0xFF3E6F91))
                        )
                    }
                    if (videosFrac > 0.01f) {
                        Box(
                            modifier = Modifier
                                .weight(videosFrac)
                                .fillMaxHeight()
                                .background(Color(0xFF7565A3))
                        )
                    }
                    if (docsFrac > 0.01f) {
                        Box(
                            modifier = Modifier
                                .weight(docsFrac)
                                .fillMaxHeight()
                                .background(Color(0xFFB87A2B))
                        )
                    }
                    Box(
                        modifier = Modifier
                            .weight((usedFrac - photosFrac - videosFrac - docsFrac).coerceAtLeast(0.05f))
                            .fillMaxHeight()
                            .background(MaterialTheme.colorScheme.primary)
                    )
                }
            }

            // Interactive Action Row: Browse Folders + Storage Details + Encrypted Private Safe
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    onClick = onOpenInternalStorage,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .weight(1.2f)
                        .heightIn(min = if (compact) 34.dp else 40.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.FolderOpen,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(if (compact) 14.dp else 16.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = "Folders",
                            fontSize = if (compact) 11.5.sp else 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 1
                        )
                        Icon(
                            imageVector = Icons.Default.ChevronRight,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.85f),
                            modifier = Modifier.size(if (compact) 14.dp else 16.dp)
                        )
                    }
                }

                Surface(
                    onClick = onOpenStorageDetails,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.1f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = if (compact) 34.dp else 40.dp)
                        .testTag("fm_storage_details_button")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(if (compact) 13.dp else 15.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Details",
                            fontSize = if (compact) 11.5.sp else 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1
                        )
                    }
                }

                Surface(
                    onClick = onOpenPrivateSafe,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .heightIn(min = if (compact) 34.dp else 40.dp)
                        .testTag("fm_pill_safe")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = if (compact) 8.dp else 10.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = "Private Safe",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(if (compact) 13.dp else 15.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (safeCount > 0) "$safeCount" else "Safe",
                            fontSize = if (compact) 11.sp else 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StorageDetailsDialog(
    stats: DeviceStorageStats,
    breakdown: StorageBreakdown,
    counts: CategoryCounts,
    isDark: Boolean,
    onDismiss: () -> Unit,
    onOpenCategory: (FileManagerCategory) -> Unit,
    onOpenTrash: () -> Unit,
    onOpenInternalStorage: () -> Unit,
    onOpenPrivateSafe: () -> Unit
) {
    val systemAndAppsBytes = (stats.usedBytes -
        breakdown.photosBytes -
        breakdown.videosBytes -
        breakdown.audioBytes -
        breakdown.docsAndOtherBytes -
        breakdown.safeBytes).coerceAtLeast(0L)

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
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "Storage Details",
                            fontFamily = FontFamily.Serif,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "${formatStorageGb(stats.usedBytes)} used of ${formatStorageGb(stats.totalBytes)}",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.58f)
                        )
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))

                StorageLegendRow(
                    label = "Photos (${counts.photos})",
                    value = formatStorageGb(breakdown.photosBytes),
                    dotColor = Color(0xFF3E6F91),
                    onClick = { onOpenCategory(FileManagerCategory.PHOTOS) }
                )
                StorageLegendRow(
                    label = "Videos (${counts.videos})",
                    value = formatStorageGb(breakdown.videosBytes),
                    dotColor = Color(0xFF7565A3),
                    onClick = { onOpenCategory(FileManagerCategory.VIDEOS) }
                )
                StorageLegendRow(
                    label = "Audio (${counts.audio})",
                    value = formatStorageGb(breakdown.audioBytes),
                    dotColor = MaterialTheme.colorScheme.primary,
                    onClick = { onOpenCategory(FileManagerCategory.AUDIO) }
                )
                StorageLegendRow(
                    label = "Docs, APKs & Archives (${counts.documents + counts.apks + counts.archives})",
                    value = formatStorageGb(breakdown.docsAndOtherBytes),
                    dotColor = Color(0xFFB87A2B),
                    onClick = { onOpenCategory(FileManagerCategory.DOCUMENTS) }
                )
                StorageLegendRow(
                    label = "Private Safe · AES-256 (${counts.safe})",
                    value = formatStorageGb(breakdown.safeBytes),
                    dotColor = Color(0xFF497A62),
                    onClick = onOpenPrivateSafe
                )
                if (counts.trash > 0) {
                    StorageLegendRow(
                        label = "Trash (${counts.trash} items)",
                        value = "Open",
                        dotColor = Color(0xFFC62828),
                        onClick = onOpenTrash
                    )
                }
                StorageLegendRow(
                    label = "Apps & System",
                    value = formatStorageGb(systemAndAppsBytes),
                    dotColor = Color(0xFF8C8882)
                )
                StorageLegendRow(
                    label = "Available Space",
                    value = formatStorageGb(stats.freeBytes),
                    dotColor = if (isDark) Color(0xFF524E47) else Color(0xFFDCD5CA)
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        onClick = onOpenPrivateSafe,
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 42.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Safe (${counts.safe})", fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                        }
                    }

                    Button(
                        onClick = onOpenInternalStorage,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 42.dp)
                    ) {
                        Text("Open Storage", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun StorageLegendRow(
    label: String,
    value: String,
    dotColor: Color,
    onClick: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 4.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = label,
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = value,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (onClick != null) {
                Icon(
                    imageVector = Icons.Default.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f),
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun CompactStoragePermissionStrip(
    hasMediaPermission: Boolean,
    hasFullFileAccess: Boolean,
    isMaximized: Boolean,
    onGrantMedia: () -> Unit,
    onGrantAllFiles: () -> Unit
) {
    val labelText = when {
        !hasMediaPermission -> "Grant media & file access"
        !hasFullFileAccess -> "Enable All Files access"
        else -> "Storage access active"
    }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.09f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Icon(
                    imageVector = Icons.Outlined.Security,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = labelText,
                    fontSize = if (isMaximized) 13.sp else 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Button(
                onClick = if (!hasMediaPermission) onGrantMedia else onGrantAllFiles,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier.heightIn(min = 30.dp)
            ) {
                Text("Allow", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

fun formatStorageGb(bytes: Long): String {
    if (bytes <= 0L) return "0 GB"
    val gb = bytes / (1000.0 * 1000.0 * 1000.0)
    return if (gb >= 100.0) {
        String.format(Locale.US, "%.0f GB", gb)
    } else if (gb >= 1.0) {
        String.format(Locale.US, "%.1f GB", gb)
    } else {
        val mb = bytes / (1000.0 * 1000.0)
        String.format(Locale.US, "%.0f MB", mb)
    }
}
