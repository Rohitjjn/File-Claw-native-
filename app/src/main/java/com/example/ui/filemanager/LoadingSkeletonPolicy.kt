package com.example.ui.filemanager

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * Policy for instant file listing without full-screen list skeletons or artificial delays.
 * A thin progress bar appears only when loading exceeds [LIST_PROGRESS_DELAY_MS] (300ms).
 * Dashboard scan skeletons live separately in `FileManagerDashboard.kt`.
 */
object CacheMissSkeletonPolicy {
    const val LIST_PROGRESS_DELAY_MS = 300L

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

    /** Always returns 0ms — no artificial delay on folder, Downloads, or Trash lists. */
    fun remainingSkeletonDelayMs(
        isTargetRoute: Boolean,
        wasCacheMiss: Boolean,
        elapsedMs: Long,
        minDurationMs: Long = 0L
    ): Long = 0L

    /** Returns true only when loading has persisted beyond [delayMs]. */
    fun shouldShowThinProgress(
        isLoading: Boolean,
        elapsedMs: Long,
        delayMs: Long = LIST_PROGRESS_DELAY_MS
    ): Boolean = isLoading && elapsedMs >= delayMs
}

/** Thin indeterminate progress bar shown only when list loading exceeds [delayMs] (300ms). */
@Composable
fun DelayedThinProgressBar(
    isLoading: Boolean,
    modifier: Modifier = Modifier,
    delayMs: Long = CacheMissSkeletonPolicy.LIST_PROGRESS_DELAY_MS
) {
    var visible by remember(isLoading) { mutableStateOf(false) }
    LaunchedEffect(isLoading, delayMs) {
        if (isLoading) {
            delay(delayMs)
            visible = true
        } else {
            visible = false
        }
    }
    if (visible) {
        LinearProgressIndicator(
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
            modifier = modifier
                .fillMaxWidth()
                .height(2.dp)
                .testTag("fm_list_progress_bar")
        )
    }
}
