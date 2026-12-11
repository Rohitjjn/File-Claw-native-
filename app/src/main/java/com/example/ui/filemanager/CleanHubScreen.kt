package com.example.ui.filemanager

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.filemanager.CleanCategorySummary
import com.example.domain.filemanager.CleanCategoryType
import com.example.domain.filemanager.CleanEngineUiState
import com.example.domain.filemanager.CleanHeroState
import com.example.ui.component.formatFileSize
import com.example.ui.theme.ClaudeOnyx
import com.example.ui.filemanager.CleanPalette

@Composable
fun CleanHubScreen(
    state: CleanEngineUiState,
    storageStats: DeviceStorageStats,
    onBack: () -> Unit,
    onStartScan: () -> Unit,
    onCancelScan: () -> Unit,
    onQuickCleanConfirmed: () -> Unit,
    onOpenCleaner: (CleanCategoryType) -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = MaterialTheme.colorScheme.background == ClaudeOnyx
    val sageColor = if (isDark) Color(0xFF56C288) else Color(0xFF2E7D5B)
    val secondaryTextColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.66f)
    val animationsEnabled = rememberCleanAnimationsEnabled()
    var showQuickCleanConfirm by remember { mutableStateOf(false) }

    val shimmerBrush = rememberCleanShimmerBrush(isDark = isDark)

    Column(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 680.dp)
            .navigationBarsPadding()
            .testTag("clean_hub_screen")
    ) {
        // Top Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("clean_hub_back")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Clean",
                    fontFamily = FontFamily.Serif,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                val subText = if (storageStats.totalBytes > 0L) {
                    "${formatFileSize(storageStats.freeBytes)} free of ${formatFileSize(storageStats.totalBytes)}"
                } else {
                    "Reclaim unused space safely"
                }
                Text(
                    text = subText,
                    fontSize = 12.sp,
                    color = secondaryTextColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(
                onClick = {
                    if (state.heroState == CleanHeroState.SCANNING) onCancelScan() else onStartScan()
                },
                modifier = Modifier
                    .size(48.dp)
                    .testTag("clean_hub_rescan")
            ) {
                Icon(
                    imageVector = Icons.Outlined.Refresh,
                    contentDescription = if (state.heroState == CleanHeroState.SCANNING) "Cancel scan" else "Rescan storage",
                    tint = CleanPalette.accent()
                )
            }
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "hero_card") {
                CleanHeroCard(
                    state = state,
                    storageStats = storageStats,
                    sageColor = sageColor,
                    secondaryTextColor = secondaryTextColor,
                    animationsEnabled = animationsEnabled,
                    onStartScan = onStartScan,
                    onCancelScan = onCancelScan,
                    onQuickCleanClick = { showQuickCleanConfirm = true }
                )
            }

            item(key = "section_header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp, bottom = 2.dp, start = 4.dp, end = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "CLEANERS",
                        fontSize = 11.5.sp,
                        letterSpacing = 0.8.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = secondaryTextColor
                    )
                    if (state.totalCleanableBytes > 0L) {
                        Text(
                            text = "${formatFileSize(state.totalCleanableBytes)} found",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = CleanPalette.accent()
                        )
                    }
                }
            }

            items(
                items = CleanCategoryType.entries,
                key = { it.name }
            ) { category ->
                val summary = state.summaries[category] ?: CleanCategorySummary(category = category)
                CleanCategoryCard(
                    category = category,
                    summary = summary,
                    sageColor = sageColor,
                    secondaryTextColor = secondaryTextColor,
                    shimmerBrush = shimmerBrush,
                    animationsEnabled = animationsEnabled,
                    onClick = { onOpenCleaner(category) }
                )
            }
        }
    }

    if (showQuickCleanConfirm) {
        val quickItems = state.safestQuickCleanItems
        val quickBytes = state.safestQuickCleanBytes
        AlertDialog(
            onDismissRequest = { showQuickCleanConfirm = false },
            title = { Text("Quick clean safest items?") },
            text = {
                Text(
                    "Moves ${quickItems.size} safe junk item(s) (${formatFileSize(quickBytes)}) — empty folders, 0-byte files, temp/log files, thumbnail caches, and OS clutter — to Trash for 30 days. You can undo right away or restore from Trash anytime."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showQuickCleanConfirm = false
                        onQuickCleanConfirmed()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CleanPalette.danger(), contentColor = Color.White),
                    modifier = Modifier.testTag("clean_quick_confirm_btn")
                ) {
                    Text("Move to Trash")
                }
            },
            dismissButton = {
                TextButton(onClick = { showQuickCleanConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun CleanHeroCard(
    state: CleanEngineUiState,
    storageStats: DeviceStorageStats,
    sageColor: Color,
    secondaryTextColor: Color,
    animationsEnabled: Boolean,
    onStartScan: () -> Unit,
    onCancelScan: () -> Unit,
    onQuickCleanClick: () -> Unit
) {
    val usedFraction = if (storageStats.totalBytes > 0L) {
        (storageStats.usedBytes.toFloat() / storageStats.totalBytes.toFloat()).coerceIn(0.04f, 0.98f)
    } else {
        0.35f
    }

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
        shadowElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("clean_hero_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when (state.heroState) {
                CleanHeroState.IDLE -> {
                    CleanHeroBroomRingIllustration(
                        progressFraction = usedFraction,
                        animationsEnabled = animationsEnabled
                    )
                    Text(
                        text = "Scan device storage",
                        fontFamily = FontFamily.Serif,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = "Find large files, exact duplicates, junk clutter, old downloads, and APKs safely.",
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        color = secondaryTextColor,
                        textAlign = TextAlign.Center
                    )
                    if (storageStats.totalBytes > 0L) {
                        StorageUsageSummaryPill(
                            storageStats = storageStats,
                            usedFraction = usedFraction,
                            secondaryTextColor = secondaryTextColor
                        )
                    }
                    Button(
                        onClick = onStartScan,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = CleanPalette.accent(), contentColor = Color.White),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("clean_scan_now_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CleaningServices,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Scan now", fontWeight = FontWeight.SemiBold)
                    }
                }

                CleanHeroState.SCANNING -> {
                    CleanRadarScanIllustration(animationsEnabled = animationsEnabled)
                    Text(
                        text = "Scanning storage...",
                        fontFamily = FontFamily.Serif,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center
                    )
                    val doneCount = state.completedStages.size
                    Text(
                        text = "$doneCount of ${CleanCategoryType.entries.size} cleaners ready · ${formatFileSize(state.totalCleanableBytes)} found so far",
                        fontSize = 12.5.sp,
                        color = secondaryTextColor,
                        textAlign = TextAlign.Center
                    )
                    LinearProgressIndicator(
                        progress = { state.scanProgressFraction.coerceIn(0.05f, 1f) },
                        color = CleanPalette.accent(),
                        trackColor = CleanPalette.track().copy(alpha = 0.45f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                    )
                    OutlinedButton(
                        onClick = onCancelScan,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("clean_cancel_scan_button")
                    ) {
                        Text("Cancel", fontWeight = FontWeight.SemiBold)
                    }
                }

                CleanHeroState.RESULTS -> {
                    CleanHeroBroomRingIllustration(
                        progressFraction = (state.totalCleanableBytes.toFloat() / (1024f * 1024f * 1024f)).coerceIn(0.22f, 0.94f),
                        animationsEnabled = animationsEnabled
                    )
                    Text(
                        text = "${formatFileSize(state.totalCleanableBytes)} can be cleaned",
                        fontFamily = FontFamily.Serif,
                        fontSize = 21.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.testTag("clean_total_cleanable_text")
                    )
                    if (state.lastFreedBytes > 0L) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = sageColor.copy(alpha = 0.14f),
                            border = BorderStroke(0.8.dp, sageColor.copy(alpha = 0.28f))
                        ) {
                            Text(
                                text = "Freed ${formatFileSize(state.lastFreedBytes)}",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = sageColor,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                            )
                        }
                    }
                    if (storageStats.totalBytes > 0L) {
                        StorageUsageSummaryPill(
                            storageStats = storageStats,
                            usedFraction = usedFraction,
                            secondaryTextColor = secondaryTextColor
                        )
                    }
                    val quickItems = state.safestQuickCleanItems
                    if (quickItems.isNotEmpty()) {
                        Button(
                            onClick = onQuickCleanClick,
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = CleanPalette.accent(), contentColor = Color.White),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("clean_quick_clean_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.CleaningServices,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                "Quick clean · ${formatFileSize(state.safestQuickCleanBytes)}",
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    } else {
                        OutlinedButton(
                            onClick = onStartScan,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, CleanPalette.accent().copy(alpha = 0.5f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = CleanPalette.accent()),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("clean_rescan_button")
                        ) {
                            Text("Scan again", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                CleanHeroState.ALL_CLEAN -> {
                    CleanAllClearCelebrationIllustration(animationsEnabled = animationsEnabled)
                    Text(
                        text = "All clean!",
                        fontFamily = FontFamily.Serif,
                        fontSize = 21.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = if (state.lastFreedBytes > 0L) {
                            "Freed ${formatFileSize(state.lastFreedBytes)} · Everything looks tidy"
                        } else {
                            "No unnecessary files found right now"
                        },
                        fontSize = 13.sp,
                        color = secondaryTextColor,
                        textAlign = TextAlign.Center
                    )
                    OutlinedButton(
                        onClick = onStartScan,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, CleanPalette.success().copy(alpha = 0.5f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = CleanPalette.success()),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("clean_scan_again_button")
                    ) {
                        Text("Scan again", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun StorageUsageSummaryPill(
    storageStats: DeviceStorageStats,
    usedFraction: Float,
    secondaryTextColor: Color
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Used ${formatFileSize(storageStats.usedBytes)}",
                fontSize = 11.5.sp,
                color = secondaryTextColor
            )
            Text(
                text = "${(usedFraction * 100f).toInt()}% full",
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        LinearProgressIndicator(
            progress = { usedFraction },
            color = CleanPalette.accent(),
            trackColor = CleanPalette.track().copy(alpha = 0.45f),
            modifier = Modifier
                .fillMaxWidth()
                .height(5.dp)
                .clip(RoundedCornerShape(3.dp))
        )
    }
}

@Composable
private fun CleanCategoryCard(
    category: CleanCategoryType,
    summary: CleanCategorySummary,
    sageColor: Color,
    secondaryTextColor: Color,
    shimmerBrush: Brush,
    animationsEnabled: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.50f)),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 74.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .testTag("clean_card_${category.name.lowercase()}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CleanCategoryIllustration(
                category = category,
                selectedCount = 0,
                animationsEnabled = animationsEnabled
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = category.title,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = category.description,
                    fontSize = 12.sp,
                    color = secondaryTextColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
            if (summary.isScanning) {
                Column(horizontalAlignment = Alignment.End) {
                    Box(
                        modifier = Modifier
                            .width(56.dp)
                            .height(14.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(shimmerBrush)
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Box(
                        modifier = Modifier
                            .width(40.dp)
                            .height(10.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(shimmerBrush)
                    )
                }
            } else {
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = if (summary.totalBytes > 0L || summary.itemCount > 0) {
                            formatFileSize(summary.totalBytes)
                        } else if (summary.hasScannedOnce) {
                            "Clean"
                        } else {
                            "--"
                        },
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (summary.totalBytes > 0L) {
                            CleanPalette.accent()
                        } else {
                            sageColor
                        }
                    )
                    Text(
                        text = if (summary.itemCount > 0) {
                            "${summary.itemCount} ${if (summary.itemCount == 1) "item" else "items"}"
                        } else if (summary.hasScannedOnce) {
                            "0 items"
                        } else {
                            "Tap to inspect"
                        },
                        fontSize = 11.5.sp,
                        color = secondaryTextColor
                    )
                }
            }
            Spacer(modifier = Modifier.width(4.dp))
            Icon(
                imageVector = Icons.Filled.ChevronRight,
                contentDescription = "Open ${category.title}",
                tint = secondaryTextColor
            )
        }
    }
}

@Composable
fun rememberCleanShimmerBrush(isDark: Boolean): Brush {
    val transition = rememberInfiniteTransition(label = "clean_shimmer")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 900f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1050, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "clean_shimmer_pos"
    )
    val colors = if (isDark) {
        listOf(Color(0xFF2D2B27), Color(0xFF3F3C36), Color(0xFF2D2B27))
    } else {
        listOf(Color(0xFFE9E4DB), Color(0xFFF6F3EC), Color(0xFFE9E4DB))
    }
    return Brush.linearGradient(
        colors = colors,
        start = Offset(progress - 260f, 0f),
        end = Offset(progress, 180f)
    )
}
