package com.example.ui.filemanager

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.SdStorage
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Usb
import com.example.data.filemanager.StorageVolumeInfo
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.ui.theme.ClaudeOnyx
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private data class CategoryTileSpec(
    val category: FileManagerCategory,
    val count: Int,
    val accentColor: Color,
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
    onOpenTags: () -> Unit,
    onOpenPrivateSafe: () -> Unit,
    onOpenTrash: () -> Unit,
    onOpenClean: () -> Unit = {},
    cleanSubtitle: String = "Find large files, duplicates & junk",
    onOpenInternalStorage: () -> Unit,
    removableVolumes: List<StorageVolumeInfo> = emptyList(),
    onOpenVolume: (StorageVolumeInfo) -> Unit = {},
    tagSummary: String = "Important, Work, Study",
    taggedCount: Int = 0,
    modifier: Modifier = Modifier
) {
    val isDark = MaterialTheme.colorScheme.background == ClaudeOnyx
    var showStorageDetailsDialog by remember { mutableStateOf(false) }

    val categories = listOf(
        CategoryTileSpec(
            category = FileManagerCategory.PHOTOS,
            count = counts.photos,
            accentColor = Color(0xFF1A73E8),
            testTag = "fm_category_photos"
        ),
        CategoryTileSpec(
            category = FileManagerCategory.VIDEOS,
            count = counts.videos,
            accentColor = Color(0xFF651FFF),
            testTag = "fm_category_videos"
        ),
        CategoryTileSpec(
            category = FileManagerCategory.AUDIO,
            count = counts.audio,
            accentColor = Color(0xFFE86C3A),
            testTag = "fm_category_audio"
        ),
        CategoryTileSpec(
            category = FileManagerCategory.DOCUMENTS,
            count = counts.documents,
            accentColor = Color(0xFF1E88E5),
            testTag = "fm_category_documents"
        ),
        CategoryTileSpec(
            category = FileManagerCategory.APKS,
            count = counts.apks,
            accentColor = Color(0xFF2EA44F),
            testTag = "fm_category_apks"
        ),
        CategoryTileSpec(
            category = FileManagerCategory.ARCHIVES,
            count = counts.archives,
            accentColor = Color(0xFF8D6E4E),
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
            label = "Tags",
            subtitle = tagSummary.ifBlank { "Important, Work, Study" },
            badge = null,
            icon = Icons.AutoMirrored.Outlined.Label,
            lightBg = Color(0xFFFCEFE8),
            lightFg = Color(0xFFCC785C),
            darkBg = Color(0xFF3A2720),
            darkFg = Color(0xFFE38E72),
            testTag = "fm_pill_tags",
            onClick = onOpenTags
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
            subtitle = "Recently deleted items",
            badge = null,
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
                            .padding(horizontal = 18.dp, vertical = 6.dp)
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
                    .verticalScroll(rememberScrollState())
                    .then(if (isMaximized) Modifier.navigationBarsPadding().padding(bottom = 18.dp) else Modifier),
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

                val shimmerBrush = rememberDashboardShimmerBrush(isDark)

                // 1. Library 6 Categories: Total Files header on top, followed directly by the 6 category boxes (no container box)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Total Files",
                        fontSize = if (isMaximized) 15.sp else 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (isLoadingCounts && totalLibraryCount == 0) {
                        Box(
                            modifier = Modifier
                                .width(if (isMaximized) 52.dp else 44.dp)
                                .height(if (isMaximized) 15.dp else 13.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(shimmerBrush)
                                .testTag("fm_total_files_shimmer")
                        )
                    } else {
                        Text(
                            text = "%,d".format(totalLibraryCount),
                            fontSize = if (isMaximized) 14.sp else 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                val gap = if (isMaximized) 10.dp else 7.dp
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("fm_categories_grid"),
                    verticalArrangement = Arrangement.spacedBy(gap)
                ) {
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

                // 2. Quick Destinations: Vertical List when Maximized, compact 2x2 pills in Sidebar
                if (isMaximized) {
                    val maximizedDestinations = quickDestinations + QuickDestinationSpec(
                        label = "Clean",
                        subtitle = cleanSubtitle,
                        badge = null,
                        icon = Icons.Outlined.CleaningServices,
                        lightBg = Color(0xFFE6F4EA),
                        lightFg = Color(0xFF188038),
                        darkBg = Color(0xFF1A3324),
                        darkFg = Color(0xFF81C995),
                        testTag = "fm_row_clean",
                        onClick = onOpenClean
                    )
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
                            maximizedDestinations.forEachIndexed { index, item ->
                                VerticalQuickOptionRow(
                                    item = item,
                                    isDark = isDark
                                )
                                if (index < maximizedDestinations.lastIndex) {
                                    HorizontalDivider(
                                        thickness = 0.75.dp,
                                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.42f),
                                        modifier = Modifier.padding(start = 60.dp, end = 14.dp)
                                    )
                                }
                            }
                        }
                    }

                    // 3. In Maximized Mode, Device Storage scrolls cleanly directly below Trash
                    InteractiveStorageDashboardCard(
                        stats = storageStats,
                        breakdown = storageBreakdown,
                        safeCount = counts.safe,
                        isLoadingStorage = isLoadingCounts && storageStats.totalBytes == 0L,
                        isDark = isDark,
                        compact = false,
                        onOpenInternalStorage = onOpenInternalStorage,
                        onOpenStorageDetails = { showStorageDetailsDialog = true },
                        onOpenPrivateSafe = onOpenPrivateSafe
                    )

                    removableVolumes.forEach { volume ->
                        RemovableVolumeCard(
                            volume = volume,
                            isDark = isDark,
                            compact = false,
                            onClick = { onOpenVolume(volume) }
                        )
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

            // Compact Sidebar keeps Device Storage (and any mounted SD/USB drives) anchored at drawer bottom
            if (!isMaximized) {
                InteractiveStorageDashboardCard(
                    stats = storageStats,
                    breakdown = storageBreakdown,
                    safeCount = counts.safe,
                    isLoadingStorage = isLoadingCounts && storageStats.totalBytes == 0L,
                    isDark = isDark,
                    compact = true,
                    onOpenInternalStorage = onOpenInternalStorage,
                    onOpenStorageDetails = { showStorageDetailsDialog = true },
                    onOpenPrivateSafe = onOpenPrivateSafe
                )
                removableVolumes.forEach { volume ->
                    RemovableVolumeCard(
                        volume = volume,
                        isDark = isDark,
                        compact = true,
                        onClick = { onOpenVolume(volume) }
                    )
                }
            }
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
private fun rememberDashboardShimmerBrush(isDark: Boolean): Brush {
    val transition = rememberInfiniteTransition(label = "dashboard_shimmer")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1000f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1100, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "dashboard_shimmer_offset"
    )
    val colors = if (isDark) {
        listOf(Color(0xFF2D2B27), Color(0xFF3E3B35), Color(0xFF2D2B27))
    } else {
        listOf(Color(0xFFEAE5DC), Color(0xFFF6F3EC), Color(0xFFEAE5DC))
    }
    return Brush.linearGradient(
        colors = colors,
        start = Offset(progress - 300f, 0f),
        end = Offset(progress, 200f)
    )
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
    val showSkeleton = isLoadingCounts && spec.count == 0
    val shimmerBrush = if (showSkeleton) rememberDashboardShimmerBrush(isDark) else null

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(if (compact) 14.dp else 18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 1.dp,
            color = Color.DarkGray.copy(alpha = 0.65f)
        ),
        shadowElevation = if (compact) 1.dp else 1.5.dp,
        modifier = modifier
            .heightIn(min = if (compact) 82.dp else 114.dp)
            .testTag(spec.testTag)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (compact) 4.dp else 8.dp, vertical = if (compact) 8.dp else 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            GoogleFilesCategoryIcon(
                category = spec.category,
                size = if (compact) 32.dp else 40.dp
            )

            Spacer(modifier = Modifier.height(if (compact) 5.dp else 7.dp))

            Text(
                text = spec.category.title,
                fontSize = if (compact) 11.sp else 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(if (compact) 2.dp else 3.dp))

            if (shimmerBrush != null) {
                Box(
                    modifier = Modifier
                        .width(if (compact) 28.dp else 36.dp)
                        .height(if (compact) 10.dp else 12.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(shimmerBrush)
                )
            } else {
                Text(
                    text = "%,d".format(spec.count),
                    fontSize = if (compact) 10.sp else 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

/**
 * Google Files-style chamfered document badge tiles matching the 6 Library categories:
 * Photos (#1A73E8 mountains+sun), Videos (#651FFF camcorder), Audio (#E86C3A eighth note),
 * Documents (#1E88E5 3 left-aligned bars), APKs (#2EA44F Android dome head),
 * Archives (#8D6E4E 3 centered zipper bars).
 */
@Composable
private fun GoogleFilesCategoryIcon(
    category: FileManagerCategory,
    size: Dp
) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val padX = w * 0.08f
        val padY = h * 0.04f
        val left = padX
        val top = padY
        val right = w - padX
        val bottom = h - padY
        val boxW = right - left
        val boxH = bottom - top
        val r = boxW * 0.18f
        val chamfer = boxW * 0.24f

        val tilePath = Path().apply {
            moveTo(left + r, top)
            lineTo(right - chamfer, top)
            lineTo(right, top + chamfer)
            lineTo(right, bottom - r)
            quadraticBezierTo(right, bottom, right - r, bottom)
            lineTo(left + r, bottom)
            quadraticBezierTo(left, bottom, left, bottom - r)
            lineTo(left, top + r)
            quadraticBezierTo(left, top, left + r, top)
            close()
        }

        val cx = left + boxW / 2f
        val cy = top + boxH / 2f + boxH * 0.02f

        when (category) {
            FileManagerCategory.PHOTOS -> {
                val bg = Color(0xFF1A73E8)
                drawPath(tilePath, color = bg)
                // Crisp white two-peak mountain silhouette + tiny sun dot
                val baseY = cy + boxH * 0.22f
                val mLeft = cx - boxW * 0.28f
                val mRight = cx + boxW * 0.28f
                val mountainPath = Path().apply {
                    moveTo(mLeft, baseY)
                    lineTo(cx - boxW * 0.07f, cy - boxH * 0.08f)
                    lineTo(cx + boxW * 0.06f, cy + boxH * 0.08f)
                    lineTo(cx + boxW * 0.14f, cy - boxH * 0.01f)
                    lineTo(mRight, baseY)
                    close()
                }
                drawPath(mountainPath, Color.White)
                drawCircle(
                    color = Color.White,
                    radius = boxW * 0.055f,
                    center = Offset(cx + boxW * 0.16f, cy - boxH * 0.14f)
                )
            }

            FileManagerCategory.VIDEOS -> {
                val bg = Color(0xFF651FFF)
                drawPath(tilePath, color = bg)
                // Crisp white camcorder body + right lens cone
                val bodyW = boxW * 0.34f
                val bodyH = boxH * 0.28f
                val bodyLeft = cx - boxW * 0.25f
                val bodyTop = cy - bodyH / 2f
                drawRoundRect(
                    color = Color.White,
                    topLeft = Offset(bodyLeft, bodyTop),
                    size = Size(bodyW, bodyH),
                    cornerRadius = CornerRadius(boxW * 0.06f, boxW * 0.06f)
                )
                val lensPath = Path().apply {
                    moveTo(bodyLeft + bodyW + boxW * 0.02f, cy - bodyH * 0.18f)
                    lineTo(bodyLeft + bodyW + boxW * 0.17f, cy - bodyH * 0.44f)
                    lineTo(bodyLeft + bodyW + boxW * 0.17f, cy + bodyH * 0.44f)
                    lineTo(bodyLeft + bodyW + boxW * 0.02f, cy + bodyH * 0.18f)
                    close()
                }
                drawPath(lensPath, Color.White)
            }

            FileManagerCategory.AUDIO -> {
                val bg = Color(0xFFE86C3A)
                drawPath(tilePath, color = bg)
                // Single crisp white eighth music note
                val stemX = cx + boxW * 0.02f
                val headR = boxW * 0.105f
                val headCy = cy + boxH * 0.13f
                val topY = cy - boxH * 0.19f
                val stroke = (boxW * 0.09f).coerceAtLeast(1.6f)
                drawCircle(
                    color = Color.White,
                    radius = headR,
                    center = Offset(stemX - headR * 0.68f, headCy)
                )
                drawLine(
                    color = Color.White,
                    start = Offset(stemX, headCy),
                    end = Offset(stemX, topY),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = Color.White,
                    start = Offset(stemX, topY),
                    end = Offset(stemX + boxW * 0.15f, topY + boxH * 0.07f),
                    strokeWidth = stroke * 1.1f,
                    cap = StrokeCap.Round
                )
            }

            FileManagerCategory.DOCUMENTS -> {
                val bg = Color(0xFF1E88E5)
                drawPath(tilePath, color = bg)
                // 3 left-aligned white horizontal bars (short top bar, two full bars)
                val lineStroke = (boxH * 0.078f).coerceAtLeast(1.6f)
                val barStartX = cx - boxW * 0.25f
                val ys = listOf(cy - boxH * 0.15f, cy + boxH * 0.01f, cy + boxH * 0.17f)
                ys.forEachIndexed { idx, yPos ->
                    val endX = if (idx == 0) barStartX + boxW * 0.24f else barStartX + boxW * 0.50f
                    drawLine(
                        color = Color.White,
                        start = Offset(barStartX, yPos),
                        end = Offset(endX, yPos),
                        strokeWidth = lineStroke,
                        cap = StrokeCap.Round
                    )
                }
            }

            FileManagerCategory.APKS -> {
                val bg = Color(0xFF2EA44F)
                drawPath(tilePath, color = bg)
                // White Android dome head with antennae and green cutout eyes
                val domeW = boxW * 0.54f
                val domeH = boxH * 0.28f
                val domeLeft = cx - domeW / 2f
                val domeTop = cy - boxH * 0.06f
                val antStroke = (boxW * 0.055f).coerceAtLeast(1.2f)
                drawLine(
                    color = Color.White,
                    start = Offset(cx - domeW * 0.24f, domeTop + domeH * 0.14f),
                    end = Offset(cx - domeW * 0.40f, domeTop - domeH * 0.36f),
                    strokeWidth = antStroke,
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = Color.White,
                    start = Offset(cx + domeW * 0.24f, domeTop + domeH * 0.14f),
                    end = Offset(cx + domeW * 0.40f, domeTop - domeH * 0.36f),
                    strokeWidth = antStroke,
                    cap = StrokeCap.Round
                )
                drawArc(
                    color = Color.White,
                    startAngle = 180f,
                    sweepAngle = 180f,
                    useCenter = true,
                    topLeft = Offset(domeLeft, domeTop),
                    size = Size(domeW, domeH * 1.85f)
                )
                val eyeR = boxW * 0.036f
                val eyeY = domeTop + domeH * 0.56f
                drawCircle(color = bg, radius = eyeR, center = Offset(cx - domeW * 0.20f, eyeY))
                drawCircle(color = bg, radius = eyeR, center = Offset(cx + domeW * 0.20f, eyeY))
            }

            FileManagerCategory.ARCHIVES -> {
                val bg = Color(0xFF8D6E4E)
                drawPath(tilePath, color = bg)
                // 3 short centered white horizontal dashes stacked vertically
                val dashW = boxW * 0.24f
                val dashH = (boxH * 0.085f).coerceAtLeast(1.8f)
                listOf(-boxH * 0.16f, 0f, boxH * 0.16f).forEach { dy ->
                    drawRoundRect(
                        color = Color.White,
                        topLeft = Offset(cx - dashW / 2f, cy + dy - dashH / 2f),
                        size = Size(dashW, dashH),
                        cornerRadius = CornerRadius(dashH * 0.3f, dashH * 0.3f)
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
        when (item.testTag) {
            "fm_pill_whatsapp" -> WhatsAppLogoGlyph(modifier = Modifier.size(QuickDestinationIconSizes.ROW_ICON_DP.dp))
            "fm_pill_downloads" -> DownloadLogoGlyph(modifier = Modifier.size(QuickDestinationIconSizes.ROW_ICON_DP.dp))
            "fm_pill_tags" -> TagsLogoGlyph(modifier = Modifier.size(QuickDestinationIconSizes.ROW_ICON_DP.dp))
            "fm_pill_trash" -> TrashLogoGlyph(modifier = Modifier.size(QuickDestinationIconSizes.ROW_ICON_DP.dp))
            "fm_row_clean", "fm_pill_clean" -> CleanLogoGlyph(modifier = Modifier.size(QuickDestinationIconSizes.ROW_ICON_DP.dp))
            else -> {
                Box(
                    modifier = Modifier
                        .size(QuickDestinationIconSizes.ROW_ICON_DP.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isDark) item.darkBg else item.lightBg),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = item.icon,
                        contentDescription = item.label,
                        tint = if (isDark) item.darkFg else item.lightFg,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.width(14.dp))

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
            when (item.testTag) {
                "fm_pill_whatsapp" -> WhatsAppLogoGlyph(modifier = Modifier.size(QuickDestinationIconSizes.PILL_ICON_DP.dp))
                "fm_pill_downloads" -> DownloadLogoGlyph(modifier = Modifier.size(QuickDestinationIconSizes.PILL_ICON_DP.dp))
                "fm_pill_tags" -> TagsLogoGlyph(modifier = Modifier.size(QuickDestinationIconSizes.PILL_ICON_DP.dp))
                "fm_pill_trash" -> TrashLogoGlyph(modifier = Modifier.size(QuickDestinationIconSizes.PILL_ICON_DP.dp))
                "fm_row_clean", "fm_pill_clean" -> CleanLogoGlyph(modifier = Modifier.size(QuickDestinationIconSizes.PILL_ICON_DP.dp))
                else -> {
                    Box(
                        modifier = Modifier
                            .size(QuickDestinationIconSizes.PILL_ICON_DP.dp)
                            .clip(CircleShape)
                            .background(if (isDark) item.darkBg else item.lightBg),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = null,
                            tint = if (isDark) item.darkFg else item.lightFg,
                            modifier = Modifier.size(11.dp)
                        )
                    }
                }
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
private fun WhatsAppLogoGlyph(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.clip(CircleShape)) {
        val w = size.width
        val h = size.height
        val s = minOf(w, h)
        val cx = w / 2f
        val cy = h / 2f

        drawCircle(color = Color(0xFF25D366))

        val strokeWidth = (s * 0.085f).coerceAtLeast(1.5f)
        val radius = s * 0.28f
        val bubbleCx = cx + s * 0.01f
        val bubbleCy = cy - s * 0.01f

        drawArc(
            color = Color.White,
            startAngle = 152f,
            sweepAngle = 318f,
            useCenter = false,
            topLeft = Offset(bubbleCx - radius, bubbleCy - radius),
            size = Size(radius * 2f, radius * 2f),
            style = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )

        val tailPath = Path().apply {
            moveTo(bubbleCx - radius * 0.34f, bubbleCy + radius * 0.94f)
            lineTo(cx - s * 0.31f, cy + s * 0.31f)
            lineTo(bubbleCx - radius * 0.88f, bubbleCy + radius * 0.47f)
        }
        drawPath(
            path = tailPath,
            color = Color.White,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )

        val phonePath = Path().apply {
            moveTo(cx - s * 0.11f, cy - s * 0.13f)
            cubicTo(
                cx - s * 0.17f, cy - s * 0.02f,
                cx - s * 0.02f, cy + s * 0.16f,
                cx + s * 0.12f, cy + s * 0.13f
            )
            lineTo(cx + s * 0.15f, cy + s * 0.08f)
            lineTo(cx + s * 0.09f, cy + s * 0.04f)
            lineTo(cx + s * 0.06f, cy + s * 0.07f)
            cubicTo(
                cx - s * 0.02f, cy + s * 0.05f,
                cx - s * 0.05f, cy + s * 0.01f,
                cx - s * 0.07f, cy - s * 0.07f
            )
            lineTo(cx - s * 0.04f, cy - s * 0.10f)
            lineTo(cx - s * 0.08f, cy - s * 0.15f)
            close()
        }
        drawPath(path = phonePath, color = Color.White)
    }
}

@Composable
private fun CircularQuickBrandCanvas(
    backdropColor: Color,
    modifier: Modifier = Modifier,
    drawForeground: androidx.compose.ui.graphics.drawscope.DrawScope.(cx: Float, cy: Float, s: Float) -> Unit
) {
    Canvas(modifier = modifier.clip(CircleShape)) {
        val w = size.width
        val h = size.height
        val s = minOf(w, h)
        drawCircle(color = backdropColor)
        drawForeground(w / 2f, h / 2f, s)
    }
}

@Composable
private fun DownloadLogoGlyph(modifier: Modifier = Modifier) {
    CircularQuickBrandCanvas(
        backdropColor = Color(0xFF2563EB),
        modifier = modifier
    ) { cx, cy, s ->
        val strokeW = (s * 0.088f).coerceAtLeast(1.4f)
        // Downward arrow shaft + chevron + rounded tray
        drawLine(
            color = Color.White,
            start = Offset(cx, cy - s * 0.23f),
            end = Offset(cx, cy + s * 0.08f),
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )
        val chevron = Path().apply {
            moveTo(cx - s * 0.14f, cy - s * 0.04f)
            lineTo(cx, cy + s * 0.10f)
            lineTo(cx + s * 0.14f, cy - s * 0.04f)
        }
        drawPath(
            path = chevron,
            color = Color.White,
            style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        val tray = Path().apply {
            moveTo(cx - s * 0.21f, cy + s * 0.11f)
            lineTo(cx - s * 0.21f, cy + s * 0.20f)
            quadraticBezierTo(cx - s * 0.21f, cy + s * 0.23f, cx - s * 0.16f, cy + s * 0.23f)
            lineTo(cx + s * 0.16f, cy + s * 0.23f)
            quadraticBezierTo(cx + s * 0.21f, cy + s * 0.23f, cx + s * 0.21f, cy + s * 0.20f)
            lineTo(cx + s * 0.21f, cy + s * 0.11f)
        }
        drawPath(
            path = tray,
            color = Color.White,
            style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

@Composable
private fun TagsLogoGlyph(modifier: Modifier = Modifier) {
    CircularQuickBrandCanvas(
        backdropColor = Color(0xFF2E7D5B),
        modifier = modifier
    ) { cx, cy, s ->
        val strokeW = (s * 0.082f).coerceAtLeast(1.3f)
        val tagPath = Path().apply {
            moveTo(cx - s * 0.20f, cy - s * 0.18f)
            lineTo(cx - s * 0.01f, cy - s * 0.18f)
            lineTo(cx + s * 0.22f, cy + s * 0.05f)
            lineTo(cx + s * 0.05f, cy + s * 0.22f)
            lineTo(cx - s * 0.18f, cy - s * 0.01f)
            close()
        }
        drawPath(
            path = tagPath,
            color = Color.White,
            style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        drawCircle(
            color = Color.White,
            radius = (s * 0.052f).coerceAtLeast(1.2f),
            center = Offset(cx - s * 0.095f, cy - s * 0.085f)
        )
    }
}

@Composable
private fun TrashLogoGlyph(modifier: Modifier = Modifier) {
    CircularQuickBrandCanvas(
        backdropColor = Color(0xFFC62828),
        modifier = modifier
    ) { cx, cy, s ->
        val strokeW = (s * 0.082f).coerceAtLeast(1.3f)
        // Top handle + lid bar
        val handle = Path().apply {
            moveTo(cx - s * 0.08f, cy - s * 0.16f)
            lineTo(cx - s * 0.06f, cy - s * 0.23f)
            lineTo(cx + s * 0.06f, cy - s * 0.23f)
            lineTo(cx + s * 0.08f, cy - s * 0.16f)
        }
        drawPath(
            path = handle,
            color = Color.White,
            style = Stroke(width = strokeW * 0.9f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        drawLine(
            color = Color.White,
            start = Offset(cx - s * 0.21f, cy - s * 0.15f),
            end = Offset(cx + s * 0.21f, cy - s * 0.15f),
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )
        val bucket = Path().apply {
            moveTo(cx - s * 0.15f, cy - s * 0.10f)
            lineTo(cx - s * 0.12f, cy + s * 0.22f)
            lineTo(cx + s * 0.12f, cy + s * 0.22f)
            lineTo(cx + s * 0.15f, cy - s * 0.10f)
        }
        drawPath(
            path = bucket,
            color = Color.White,
            style = Stroke(width = strokeW * 0.92f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        drawLine(
            color = Color.White,
            start = Offset(cx - s * 0.045f, cy - s * 0.03f),
            end = Offset(cx - s * 0.035f, cy + s * 0.14f),
            strokeWidth = strokeW * 0.78f,
            cap = StrokeCap.Round
        )
        drawLine(
            color = Color.White,
            start = Offset(cx + s * 0.045f, cy - s * 0.03f),
            end = Offset(cx + s * 0.035f, cy + s * 0.14f),
            strokeWidth = strokeW * 0.78f,
            cap = StrokeCap.Round
        )
    }
}

@Composable
private fun CleanLogoGlyph(modifier: Modifier = Modifier) {
    CircularQuickBrandCanvas(
        backdropColor = Color(0xFF2563EB),
        modifier = modifier
    ) { cx, cy, s ->
        // 4-point primary star sparkle + small secondary sparkle
        val star = Path().apply {
            val r = s * 0.24f
            val sx = cx - s * 0.03f
            val sy = cy + s * 0.02f
            moveTo(sx, sy - r)
            quadraticBezierTo(sx, sy, sx + r, sy)
            quadraticBezierTo(sx, sy, sx, sy + r)
            quadraticBezierTo(sx, sy, sx - r, sy)
            quadraticBezierTo(sx, sy, sx, sy - r)
            close()
            // subtle secondary spark top-right
            val m = s * 0.10f
            val mx = cx + s * 0.18f
            val my = cy - s * 0.17f
            moveTo(mx, my - m)
            quadraticBezierTo(mx, my, mx + m, my)
            quadraticBezierTo(mx, my, mx, my + m)
            quadraticBezierTo(mx, my, mx - m, my)
            quadraticBezierTo(mx, my, mx, my - m)
            close()
        }
        drawPath(path = star, color = Color.White)
    }
}

@Composable
private fun InteractiveStorageDashboardCard(
    stats: DeviceStorageStats,
    breakdown: StorageBreakdown,
    safeCount: Int,
    isLoadingStorage: Boolean = false,
    isDark: Boolean,
    compact: Boolean,
    onOpenInternalStorage: () -> Unit,
    onOpenStorageDetails: () -> Unit,
    onOpenPrivateSafe: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shimmerBrush = if (isLoadingStorage) rememberDashboardShimmerBrush(isDark) else null
    val animatedFraction by animateFloatAsState(
        targetValue = stats.usedFraction.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 480, easing = FastOutSlowInEasing),
        label = "storage_bar_fill"
    )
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
                    if (shimmerBrush != null) {
                        Spacer(modifier = Modifier.height(3.dp))
                        Box(
                            modifier = Modifier
                                .width(if (compact) 58.dp else 72.dp)
                                .height(if (compact) 10.dp else 12.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(shimmerBrush)
                        )
                    } else {
                        Text(
                            text = "${formatStorageGb(stats.freeBytes)} free",
                            fontSize = if (compact) 10.5.sp else 12.sp,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.56f)
                        )
                    }
                }

                if (shimmerBrush != null) {
                    Box(
                        modifier = Modifier
                            .width(if (compact) 86.dp else 112.dp)
                            .height(if (compact) 20.dp else 26.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(shimmerBrush)
                    )
                } else {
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
            }

            // Solid Claude orange Storage Progress Bar (or shimmer bar on initial load)
            if (shimmerBrush != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (compact) 8.dp else 11.dp)
                        .clip(CircleShape)
                        .background(shimmerBrush)
                        .testTag("fm_storage_bar_shimmer")
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (compact) 8.dp else 11.dp)
                        .clip(CircleShape)
                        .background(if (isDark) Color(0xFF33302B) else Color(0xFFF0EBE1))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(usedFrac)
                            .fillMaxHeight()
                            .background(MaterialTheme.colorScheme.primary)
                    )
                }
            }

            // Interactive Action Row: Browse Folders + Storage Details + Encrypted Private Safe (all filled with Claude orange)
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
                        .weight(1.1f)
                        .heightIn(min = if (compact) 34.dp else 40.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.FolderOpen,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(if (compact) 14.dp else 16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Folders",
                            fontSize = if (compact) 11.sp else 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 1
                        )
                    }
                }

                Surface(
                    onClick = onOpenStorageDetails,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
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
                            tint = Color.White,
                            modifier = Modifier.size(if (compact) 13.dp else 15.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Details",
                            fontSize = if (compact) 11.sp else 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 1
                        )
                    }
                }

                Surface(
                    onClick = onOpenPrivateSafe,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = if (compact) 34.dp else 40.dp)
                        .testTag("fm_pill_safe")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = "Private Safe",
                            tint = Color.White,
                            modifier = Modifier.size(if (compact) 13.dp else 15.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Safe",
                            fontSize = if (compact) 11.sp else 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RemovableVolumeCard(
    volume: StorageVolumeInfo,
    isDark: Boolean,
    compact: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isUsb = volume.label.contains("usb", ignoreCase = true) ||
        volume.label.contains("otg", ignoreCase = true) ||
        volume.rootPath.contains("usb", ignoreCase = true)
    val animatedFraction by animateFloatAsState(
        targetValue = volume.usedFraction.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing),
        label = "volume_bar_fill"
    )
    val usedFrac = if (volume.totalBytes > 0L) animatedFraction.coerceAtLeast(0.03f) else 0f

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(if (compact) 16.dp else 20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.62f)),
        shadowElevation = 0.75.dp,
        modifier = modifier
            .fillMaxWidth()
            .testTag("fm_volume_card_${volume.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (compact) 11.dp else 16.dp, vertical = if (compact) 9.dp else 13.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(if (compact) 30.dp else 36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isUsb) Icons.Outlined.Usb else Icons.Outlined.SdStorage,
                        contentDescription = volume.label,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(if (compact) 17.dp else 20.dp)
                    )
                }
                Spacer(modifier = Modifier.width(if (compact) 9.dp else 12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = volume.label,
                        fontSize = if (compact) 12.5.sp else 14.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (volume.totalBytes > 0L) {
                            "${formatStorageGb(volume.freeBytes)} free · ${if (isUsb) "USB Drive" else "SD Card"}"
                        } else {
                            if (isUsb) "USB Drive · Mounted" else "SD Card · Mounted"
                        },
                        fontSize = if (compact) 10.sp else 11.5.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.56f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (volume.totalBytes > 0L) {
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = formatStorageGb(volume.usedBytes),
                            fontSize = if (compact) 12.sp else 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "/ ${formatStorageGb(volume.totalBytes)}",
                            fontSize = if (compact) 9.5.sp else 11.sp,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                }
                Icon(
                    imageVector = Icons.Default.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.36f),
                    modifier = Modifier.size(18.dp)
                )
            }

            if (volume.totalBytes > 0L) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (compact) 6.dp else 8.dp)
                        .clip(CircleShape)
                        .background(if (isDark) Color(0xFF33302B) else Color(0xFFF0EBE1))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(usedFrac)
                            .fillMaxHeight()
                            .background(MaterialTheme.colorScheme.primary)
                    )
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
                    dotColor = Color(0xFF007AFF),
                    onClick = { onOpenCategory(FileManagerCategory.PHOTOS) }
                )
                StorageLegendRow(
                    label = "Videos (${counts.videos})",
                    value = formatStorageGb(breakdown.videosBytes),
                    dotColor = Color(0xFF5856D6),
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
                    label = "Private Safe · AES-256",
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
