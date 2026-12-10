package com.example.ui.filemanager

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

/**
 * Policy governing in-place shimmer skeletons for Downloads and Trash cache misses.
 * Ensures ~500ms smooth skeleton display when cache is cold, while returning 0ms delay
 * for cache hits and normal folder/route navigation.
 */
object CacheMissSkeletonPolicy {
    const val CACHE_MISS_SKELETON_MIN_MS = 500L

    fun isDownloadsPath(path: String, resolvedDownloadsPath: String?): Boolean {
        val clean = path.replace('\\', '/').trimEnd('/')
        val resolvedClean = resolvedDownloadsPath?.replace('\\', '/')?.trimEnd('/')
        if (!resolvedClean.isNullOrBlank() && clean.equals(resolvedClean, ignoreCase = true)) {
            return true
        }
        val lastSeg = clean.substringAfterLast('/', "")
        return lastSeg.equals("Download", ignoreCase = true) ||
            lastSeg.equals("Downloads", ignoreCase = true)
    }

    fun remainingSkeletonDelayMs(
        isTargetRoute: Boolean,
        wasCacheMiss: Boolean,
        elapsedMs: Long,
        minDurationMs: Long = CACHE_MISS_SKELETON_MIN_MS
    ): Long {
        if (!isTargetRoute || !wasCacheMiss) return 0L
        return (minDurationMs - elapsedMs.coerceAtLeast(0L)).coerceAtLeast(0L)
    }
}

@Composable
fun FileListSkeletonState(
    isMaximized: Boolean,
    modifier: Modifier = Modifier,
    rowCount: Int = 7
) {
    val isDark = isSystemInDarkTheme()
    val transition = rememberInfiniteTransition(label = "fm_list_skeleton")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1000f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1050, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "fm_list_skeleton_offset"
    )
    val shimmerColors = if (isDark) {
        listOf(Color(0xFF2D2B27), Color(0xFF3E3B35), Color(0xFF2D2B27))
    } else {
        listOf(Color(0xFFEAE5DC), Color(0xFFF6F3EC), Color(0xFFEAE5DC))
    }
    val brush = Brush.linearGradient(
        colors = shimmerColors,
        start = Offset(progress - 280f, 0f),
        end = Offset(progress, 180f)
    )

    LazyColumn(
        contentPadding = PaddingValues(vertical = 8.dp, horizontal = if (isMaximized) 14.dp else 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        userScrollEnabled = false,
        modifier = modifier
            .fillMaxSize()
            .testTag("fm_list_skeleton_state")
    ) {
        items(rowCount) { idx ->
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 10.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(brush)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        val titleFraction = when (idx % 3) {
                            0 -> 0.68f
                            1 -> 0.54f
                            else -> 0.78f
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(titleFraction)
                                .height(13.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(brush)
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.38f)
                                .height(10.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(brush)
                        )
                    }
                }
            }
        }
    }
}
