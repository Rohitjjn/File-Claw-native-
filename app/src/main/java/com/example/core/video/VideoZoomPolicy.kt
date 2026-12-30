package com.example.core.video

import java.util.Locale
import kotlin.math.abs

/** Pure-Kotlin policy for pinch-to-zoom clamping, snap-back, and label formatting on the video surface. */
object VideoZoomPolicy {
    const val MIN_ZOOM = 1f
    const val MAX_ZOOM = 4f

    /** Clamps a raw scale factor into `1f..4f` (NaN/non-finite collapses to `1f`). */
    fun clampZoom(raw: Float): Float =
        if (!raw.isFinite()) MIN_ZOOM else raw.coerceIn(MIN_ZOOM, MAX_ZOOM)

    /** Returns true when a pinch zoom level should snap back cleanly to the unzoomed fit (`1f`). */
    fun shouldSnapBackToOne(zoom: Float): Boolean =
        !zoom.isFinite() || zoom <= MIN_ZOOM

    /** Applies a multiplicative pinch factor and clamps the result to `1f..4f`. */
    fun applyZoomDelta(currentZoom: Float, factor: Float): Float {
        if (!factor.isFinite() || factor <= 0f) return clampZoom(currentZoom)
        return clampZoom(clampZoom(currentZoom) * factor)
    }

    /** Formats zoom magnification as `"2.3x"` (1 decimal, dropping `.0` for exact values like `"2x"`). */
    fun formatZoomLabel(zoom: Float): String {
        val clamped = clampZoom(zoom)
        val roundedTenths = (clamped * 10f).toInt() / 10f
        val formatted = String.format(Locale.ENGLISH, "%.1f", clamped)
        val trimmed = if (formatted.endsWith(".0") || abs(clamped - roundedTenths) < 0.001f && formatted.endsWith(".0")) {
            formatted.dropLast(2)
        } else {
            formatted
        }
        return "${trimmed}x"
    }

    /** Formats zoom magnification as a percentage (e.g. `"100%"`, `"150%"`, `"230%"`). */
    fun formatZoomPercent(zoom: Float): String {
        val pct = kotlin.math.round(clampZoom(zoom) * 100f).toInt()
        return "$pct%"
    }

    /** Returns true for VLC or NextLib FFmpeg SW decoders where surface resizing replaces graphicsLayer zoom. */
    fun shouldUseResizedSurfaceZoom(usingVlc: Boolean, videoDecoderName: String?): Boolean =
        usingVlc || VideoDecoderPolicy.classifyDecoderKind(videoDecoderName) == "FFmpeg SW"

    /** Returns true if a rotation angle swaps width and height (90° or 270°). */
    fun isTransposedRotation(rotationDegrees: Int): Boolean {
        val norm = ((rotationDegrees % 360) + 360) % 360
        return norm == 90 || norm == 270
    }

    /**
     * Maps libVLC `IMedia.VideoTrack.Orientation` integer constants to degrees:
     * TopLeft(0)=0, BottomRight(3)=180, RightBottom(4)/LeftTop(5)=90, RightTop(6)/LeftBottom(7)=270.
     */
    fun vlcOrientationToDegrees(vlcOrientation: Int): Int = when (vlcOrientation) {
        3 -> 180
        4, 5 -> 90
        6, 7 -> 270
        else -> 0
    }

    /**
     * Computes the VLC scale factor that fits a video (with sample aspect ratio and rotation)
     * inside `(viewW, viewH)`. Returns `0f` when dimensions are invalid.
     */
    fun computeVlcFitScale(
        viewW: Int,
        viewH: Int,
        videoW: Int,
        videoH: Int,
        sarNum: Int = 1,
        sarDen: Int = 1,
        rotationDegrees: Int = 0
    ): Float {
        if (viewW <= 0 || viewH <= 0 || videoW <= 0 || videoH <= 0) return 0f
        val sar = if (sarNum > 0 && sarDen > 0) sarNum.toFloat() / sarDen.toFloat() else 1f
        val displayW = videoW.toFloat() * sar
        val displayH = videoH.toFloat()
        val effW = if (isTransposedRotation(rotationDegrees)) displayH else displayW
        val effH = if (isTransposedRotation(rotationDegrees)) displayW else displayH
        if (!effW.isFinite() || !effH.isFinite() || effW <= 0f || effH <= 0f) return 0f
        val scale = minOf(viewW.toFloat() / effW, viewH.toFloat() / effH)
        return if (scale.isFinite() && scale > 0f) scale else 0f
    }

    /**
     * Computes the exact value to pass to libVLC `MediaPlayer.setScale(Float)`:
     * - Returns `0f` at unzoomed Fit (`zoom <= 1.01f`), letting VLC fit natively.
     * - Otherwise returns `fitScale * clampedZoom` so pinch magnification matches ExoPlayer.
     */
    fun computeVlcScale(
        viewW: Int,
        viewH: Int,
        videoW: Int,
        videoH: Int,
        sarNum: Int = 1,
        sarDen: Int = 1,
        rotationDegrees: Int = 0,
        zoom: Float
    ): Float {
        val clamped = clampZoom(zoom)
        if (clamped <= 1.01f) return 0f
        val fitScale = computeVlcFitScale(viewW, viewH, videoW, videoH, sarNum, sarDen, rotationDegrees)
        if (fitScale <= 0f) return 0f
        return fitScale * clamped
    }
}
