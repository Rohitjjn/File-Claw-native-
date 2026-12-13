package com.example.ui.filemanager

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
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
import com.example.ui.mascot.CleanMascotInput
import com.example.ui.mascot.CleanMascotStateMachine
import com.example.ui.mascot.MascotEmotion
import kotlinx.coroutines.delay
import kotlin.math.roundToLong

@Composable
fun CleanHubScreen(
    state: CleanEngineUiState,
    storageStats: DeviceStorageStats,
    onBack: () -> Unit,
    onStartScan: () -> Unit,
    onCancelScan: () -> Unit,
    onQuickCleanConfirmed: () -> Unit,
    onOpenCleaner: (CleanCategoryType) -> Unit,
    modifier: Modifier = Modifier,
    hasStoragePermission: Boolean = true,
    is3dAnimationsEnabled: Boolean = true,
    onToggle3dAnimations: (Boolean) -> Unit = {}
) {
    val cleanColors = rememberCleanColors()
    val systemAnimationsEnabled = rememberCleanAnimationsEnabled()
    var showQuickCleanConfirm by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }

    val mascotStateMachine = remember { CleanMascotStateMachine() }
    var mascotClockTick by remember { mutableIntStateOf(0) }
    val usedFraction = if (storageStats.totalBytes > 0L) {
        (storageStats.usedBytes.toFloat() / storageStats.totalBytes.toFloat()).coerceIn(0.04f, 0.99f)
    } else {
        0.35f
    }
    val mascotInput = CleanMascotInput(
        heroState = state.heroState,
        usedStorageFraction = usedFraction,
        totalCleanableBytes = state.totalCleanableBytes,
        lastFreedBytes = state.lastFreedBytes,
        lastFreedAtMs = state.lastFreedAtMs,
        hasStoragePermission = hasStoragePermission,
        hasScanError = !state.scanError.isNullOrBlank()
    )
    val mascotUpdate = remember(mascotInput, mascotClockTick) {
        runCatching { mascotStateMachine.evaluate(mascotInput) }
            .getOrElse { com.example.ui.mascot.MascotEmotionUpdate(MascotEmotion.IDLE) }
    }
    LaunchedEffect(mascotUpdate.emotion, mascotUpdate.nextTransitionInMs, mascotClockTick) {
        val nextMs = mascotUpdate.nextTransitionInMs
        if (nextMs != null) {
            delay(nextMs)
            mascotClockTick++
        }
    }

    val shimmerBrush = rememberCleanShimmerBrush(isDark = cleanColors.isDark)
    val showStickyQuickCleanBar =
        state.heroState == CleanHeroState.RESULTS && state.safestQuickCleanItems.isNotEmpty()

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(cleanColors.background)
            .widthIn(max = 680.dp)
            .navigationBarsPadding()
            .pointerInput(mascotStateMachine) {
                var lastBumpMs = 0L
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Initial)
                        val now = System.currentTimeMillis()
                        if (now - lastBumpMs >= 100L) {
                            lastBumpMs = now
                            mascotStateMachine.recordInteraction()
                            if (mascotUpdate.emotion == MascotEmotion.SLEEPY) {
                                mascotClockTick++
                            }
                        }
                    }
                }
            }
            .testTag("clean_hub_screen")
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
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
                        tint = cleanColors.textPrimary
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Clean",
                        fontFamily = FontFamily.Serif,
                        fontSize = 21.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = cleanColors.textPrimary
                    )
                    val subText = if (storageStats.totalBytes > 0L) {
                        "${formatFileSize(storageStats.freeBytes)} free of ${formatFileSize(storageStats.totalBytes)}"
                    } else {
                        "Reclaim unused space safely"
                    }
                    Text(
                        text = subText,
                        fontSize = 12.sp,
                        color = cleanColors.textSecondary,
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
                        tint = cleanColors.accentBlue
                    )
                }
                Box {
                    IconButton(
                        onClick = { showOverflowMenu = true },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("clean_hub_more")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = "Clean settings",
                            tint = cleanColors.textPrimary
                        )
                    }
                    DropdownMenu(
                        expanded = showOverflowMenu,
                        onDismissRequest = { showOverflowMenu = false },
                        modifier = Modifier.background(cleanColors.cardSurface)
                    ) {
                        DropdownMenuItem(
                            text = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.AutoAwesome,
                                        contentDescription = null,
                                        tint = cleanColors.accentBlue,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "3D animations",
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = cleanColors.textPrimary
                                        )
                                        Text(
                                            text = "Interactive mascots",
                                            fontSize = 11.sp,
                                            color = cleanColors.textSecondary
                                        )
                                    }
                                    Switch(
                                        checked = is3dAnimationsEnabled,
                                        onCheckedChange = { checked ->
                                            onToggle3dAnimations(checked)
                                        },
                                        colors = SwitchDefaults.colors(
                                            checkedThumbColor = Color.White,
                                            checkedTrackColor = cleanColors.accentBlue
                                        ),
                                        modifier = Modifier.testTag("clean_3d_animations_switch")
                                    )
                                }
                            },
                            onClick = { onToggle3dAnimations(!is3dAnimationsEnabled) },
                            modifier = Modifier.testTag("clean_menu_3d_toggle")
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = if (state.heroState == CleanHeroState.SCANNING) "Cancel scan" else "Rescan storage",
                                    color = cleanColors.textPrimary
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.Refresh,
                                    contentDescription = null,
                                    tint = cleanColors.accentBlue,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            onClick = {
                                showOverflowMenu = false
                                if (state.heroState == CleanHeroState.SCANNING) onCancelScan() else onStartScan()
                            },
                            modifier = Modifier.testTag("clean_menu_rescan")
                        )
                    }
                }
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 8.dp,
                    bottom = if (showStickyQuickCleanBar) 96.dp else 18.dp
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item(key = "hero_card") {
                    CleanHeroCard(
                        state = state,
                        storageStats = storageStats,
                        colors = cleanColors,
                        animationsEnabled = systemAnimationsEnabled,
                        is3dAnimationsEnabled = is3dAnimationsEnabled,
                        mascotEmotion = mascotUpdate.emotion,
                        mascotIntensity = mascotUpdate.intensity,
                        hasStoragePermission = hasStoragePermission,
                        onMascotTap = {
                            mascotStateMachine.recordInteraction()
                            mascotClockTick++
                        },
                        onStartScan = {
                            mascotStateMachine.recordInteraction()
                            mascotClockTick++
                            onStartScan()
                        },
                        onCancelScan = {
                            mascotStateMachine.recordInteraction()
                            mascotClockTick++
                            onCancelScan()
                        },
                        onQuickCleanClick = {
                            mascotStateMachine.recordInteraction()
                            mascotClockTick++
                            showQuickCleanConfirm = true
                        }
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
                            color = cleanColors.textSecondary
                        )
                        if (state.totalCleanableBytes > 0L) {
                            Text(
                                text = "${formatFileSize(state.totalCleanableBytes)} found",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = cleanColors.accentBlue
                            )
                        }
                    }
                }

                itemsIndexed(
                    items = CleanCategoryType.entries,
                    key = { _, cat -> cat.name }
                ) { index, category ->
                    val summary = state.summaries[category] ?: CleanCategorySummary(category = category)
                    CleanCategoryCard(
                        index = index,
                        category = category,
                        summary = summary,
                        colors = cleanColors,
                        shimmerBrush = shimmerBrush,
                        animationsEnabled = systemAnimationsEnabled,
                        onClick = { onOpenCleaner(category) }
                    )
                }
            }
        }

        // Sticky translucent Quick Clean bar
        AnimatedVisibility(
            visible = showStickyQuickCleanBar,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
        ) {
            Surface(
                tonalElevation = 3.dp,
                shadowElevation = 6.dp,
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                color = cleanColors.cardSurface.copy(alpha = 0.94f),
                border = BorderStroke(1.dp, cleanColors.border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${state.safestQuickCleanItems.size} safe junk items ready",
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = cleanColors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${formatFileSize(state.safestQuickCleanBytes)} · 30-day Trash safety",
                            fontSize = 11.5.sp,
                            color = cleanColors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Button(
                        onClick = { showQuickCleanConfirm = true },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = cleanColors.accentBlue,
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("clean_sticky_quick_clean_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CleaningServices,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Quick clean", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }

    if (showQuickCleanConfirm) {
        val quickItems = state.safestQuickCleanItems
        val quickBytes = state.safestQuickCleanBytes
        AlertDialog(
            onDismissRequest = { showQuickCleanConfirm = false },
            containerColor = cleanColors.cardSurface,
            titleContentColor = cleanColors.textPrimary,
            textContentColor = cleanColors.textSecondary,
            title = { Text("Quick clean safest items?", fontWeight = FontWeight.SemiBold) },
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
                    colors = ButtonDefaults.buttonColors(
                        containerColor = cleanColors.accentRed,
                        contentColor = Color.White
                    ),
                    modifier = Modifier.testTag("clean_quick_confirm_btn")
                ) {
                    Text("Move to Trash", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showQuickCleanConfirm = false },
                    colors = ButtonDefaults.textButtonColors(contentColor = cleanColors.textSecondary)
                ) {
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
    colors: CleanColors,
    animationsEnabled: Boolean,
    is3dAnimationsEnabled: Boolean,
    mascotEmotion: MascotEmotion,
    mascotIntensity: Float,
    hasStoragePermission: Boolean,
    onMascotTap: () -> Unit,
    onStartScan: () -> Unit,
    onCancelScan: () -> Unit,
    onQuickCleanClick: () -> Unit
) {
    val usedFraction = if (storageStats.totalBytes > 0L) {
        (storageStats.usedBytes.toFloat() / storageStats.totalBytes.toFloat()).coerceIn(0.04f, 0.99f)
    } else {
        0.35f
    }

    val targetCleanableFloat = state.totalCleanableBytes.toFloat()
    val animatedCleanableBytes by animateFloatAsState(
        targetValue = targetCleanableFloat,
        animationSpec = tween(durationMillis = if (animationsEnabled) 550 else 0, easing = FastOutSlowInEasing),
        label = "clean_count_up"
    )
    val displayedCleanableBytes = animatedCleanableBytes.roundToLong().coerceAtLeast(0L)

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = colors.cardSurface,
        border = BorderStroke(1.dp, colors.border),
        shadowElevation = if (colors.isDark) 0.dp else 1.5.dp,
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
            if (!hasStoragePermission) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = colors.accentRedContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Storage permission is needed to scan all folders",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.accentRed,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            } else if (!state.scanError.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = colors.accentRedContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = state.scanError,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.accentRed,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }

            when (state.heroState) {
                CleanHeroState.IDLE -> {
                    CleanHeroBroomRingIllustration(
                        progressFraction = usedFraction,
                        animationsEnabled = animationsEnabled,
                        is3dAnimationsEnabled = is3dAnimationsEnabled,
                        emotion = mascotEmotion,
                        emotionIntensity = mascotIntensity,
                        fillLevel = usedFraction,
                        onMascotTap = onMascotTap
                    )
                    Text(
                        text = "Scan device storage",
                        fontFamily = FontFamily.Serif,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textPrimary,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = "Find large files, exact duplicates, junk clutter, old downloads, and APKs safely.",
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        color = colors.textSecondary,
                        textAlign = TextAlign.Center
                    )
                    if (storageStats.totalBytes > 0L) {
                        StorageUsageSummaryPill(
                            storageStats = storageStats,
                            usedFraction = usedFraction,
                            colors = colors
                        )
                    }
                    Button(
                        onClick = onStartScan,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.accentBlue,
                            contentColor = Color.White
                        ),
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
                    CleanRadarScanIllustration(
                        animationsEnabled = animationsEnabled,
                        is3dAnimationsEnabled = is3dAnimationsEnabled,
                        fillLevel = usedFraction,
                        onMascotTap = onMascotTap
                    )
                    Text(
                        text = "Scanning storage...",
                        fontFamily = FontFamily.Serif,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textPrimary,
                        textAlign = TextAlign.Center
                    )
                    val doneCount = state.completedStages.size
                    Text(
                        text = "$doneCount of ${CleanCategoryType.entries.size} cleaners ready · ${formatFileSize(displayedCleanableBytes)} found so far",
                        fontSize = 12.5.sp,
                        color = colors.textSecondary,
                        textAlign = TextAlign.Center
                    )
                    LinearProgressIndicator(
                        progress = { state.scanProgressFraction.coerceIn(0.05f, 1f) },
                        color = colors.accentBlue,
                        trackColor = colors.trackNeutral,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                    )
                    OutlinedButton(
                        onClick = onCancelScan,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, colors.border),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.textPrimary),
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
                        animationsEnabled = animationsEnabled,
                        is3dAnimationsEnabled = is3dAnimationsEnabled,
                        emotion = mascotEmotion,
                        emotionIntensity = mascotIntensity,
                        fillLevel = usedFraction,
                        onMascotTap = onMascotTap
                    )
                    Text(
                        text = "${formatFileSize(displayedCleanableBytes)} can be cleaned",
                        fontFamily = FontFamily.Serif,
                        fontSize = 21.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textPrimary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.testTag("clean_total_cleanable_text")
                    )
                    if (state.lastFreedBytes > 0L) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = colors.accentGreenContainer,
                            border = BorderStroke(0.8.dp, colors.accentGreenBorder)
                        ) {
                            Text(
                                text = "Freed ${formatFileSize(state.lastFreedBytes)}",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.accentGreen,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                            )
                        }
                    }
                    if (storageStats.totalBytes > 0L) {
                        StorageUsageSummaryPill(
                            storageStats = storageStats,
                            usedFraction = usedFraction,
                            colors = colors
                        )
                    }
                    val quickItems = state.safestQuickCleanItems
                    if (quickItems.isNotEmpty()) {
                        Button(
                            onClick = onQuickCleanClick,
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.accentBlue,
                                contentColor = Color.White
                            ),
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
                            border = BorderStroke(1.dp, colors.accentBlueBorder),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.accentBlue),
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
                    CleanAllClearCelebrationIllustration(
                        animationsEnabled = animationsEnabled,
                        is3dAnimationsEnabled = is3dAnimationsEnabled,
                        emotion = mascotEmotion,
                        emotionIntensity = mascotIntensity,
                        fillLevel = usedFraction,
                        onMascotTap = onMascotTap
                    )
                    Text(
                        text = "All clean!",
                        fontFamily = FontFamily.Serif,
                        fontSize = 21.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textPrimary,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = if (state.lastFreedBytes > 0L) {
                            "Freed ${formatFileSize(state.lastFreedBytes)} · Everything looks tidy"
                        } else {
                            "No unnecessary files found right now"
                        },
                        fontSize = 13.sp,
                        color = colors.textSecondary,
                        textAlign = TextAlign.Center
                    )
                    OutlinedButton(
                        onClick = onStartScan,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, colors.accentGreenBorder),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.accentGreen),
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
    colors: CleanColors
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
                color = colors.textSecondary
            )
            Text(
                text = "${(usedFraction * 100f).toInt()}% full",
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                color = colors.textPrimary
            )
        }
        LinearProgressIndicator(
            progress = { usedFraction },
            color = colors.accentBlue,
            trackColor = colors.trackNeutral,
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
        )
    }
}

@Composable
private fun CleanCategoryCard(
    index: Int,
    category: CleanCategoryType,
    summary: CleanCategorySummary,
    colors: CleanColors,
    shimmerBrush: Brush,
    animationsEnabled: Boolean,
    onClick: () -> Unit
) {
    val accent = remember(category, colors) { categoryAccentFor(category, colors) }
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed && animationsEnabled) 0.985f else 1f,
        animationSpec = tween(durationMillis = 120),
        label = "clean_card_press"
    )

    var visible by remember { mutableStateOf(!animationsEnabled) }
    LaunchedEffect(animationsEnabled) {
        visible = true
    }
    val staggerAlpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (animationsEnabled) 220 else 0,
            delayMillis = if (animationsEnabled) (index * 35).coerceAtMost(210) else 0,
            easing = FastOutSlowInEasing
        ),
        label = "clean_card_alpha_$index"
    )
    val staggerOffsetY by animateFloatAsState(
        targetValue = if (visible) 0f else 14f,
        animationSpec = tween(
            durationMillis = if (animationsEnabled) 220 else 0,
            delayMillis = if (animationsEnabled) (index * 35).coerceAtMost(210) else 0,
            easing = FastOutSlowInEasing
        ),
        label = "clean_card_slide_$index"
    )

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = colors.cardSurface,
        border = BorderStroke(1.dp, colors.border),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 76.dp)
            .graphicsLayer {
                alpha = staggerAlpha
                translationY = staggerOffsetY
                scaleX = pressScale
                scaleY = pressScale
            }
            .clip(RoundedCornerShape(16.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = onClick
            )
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
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = category.description,
                    fontSize = 12.sp,
                    color = colors.textSecondary,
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
                        color = when {
                            summary.totalBytes > 0L -> accent.tint
                            summary.hasScannedOnce -> colors.accentGreen
                            else -> colors.textSecondary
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
                        color = colors.textSecondary
                    )
                }
            }
            Spacer(modifier = Modifier.width(4.dp))
            Icon(
                imageVector = Icons.Filled.ChevronRight,
                contentDescription = "Open ${category.title}",
                tint = colors.textSecondary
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
        listOf(Color(0xFF232830), Color(0xFF333A46), Color(0xFF232830))
    } else {
        listOf(Color(0xFFE2E8F0), Color(0xFFF1F5F9), Color(0xFFE2E8F0))
    }
    return Brush.linearGradient(
        colors = colors,
        start = Offset(progress - 260f, 0f),
        end = Offset(progress, 180f)
    )
}
