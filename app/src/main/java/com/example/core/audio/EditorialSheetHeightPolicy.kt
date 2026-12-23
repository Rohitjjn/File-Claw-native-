package com.example.core.audio

/**
 * Computes responsive max heights for editorial player bottom sheets and modals so
 * portrait upper bounds are preserved while landscape viewports (~360dp tall) never clip.
 */
object EditorialSheetHeightPolicy {
    const val PORTRAIT_SHEET_CAP_DP = 620f
    const val PORTRAIT_FULL_SHEET_CAP_DP = 720f
    const val PORTRAIT_MODAL_CAP_DP = 620f
    const val MODAL_VERTICAL_MARGIN_DP = 40f

    fun portraitCapForFraction(maxHeightFraction: Float): Float =
        if (maxHeightFraction < 1f) PORTRAIT_SHEET_CAP_DP else PORTRAIT_FULL_SHEET_CAP_DP

    fun computeSheetMaxHeightDp(
        availableHeightDp: Float,
        maxHeightFraction: Float,
        portraitCapDp: Float = portraitCapForFraction(maxHeightFraction)
    ): Float {
        if (availableHeightDp <= 0f || maxHeightFraction <= 0f) return 0f
        val safeFraction = maxHeightFraction.coerceIn(0f, 1f)
        return minOf(availableHeightDp * safeFraction, portraitCapDp)
    }

    fun computeModalMaxHeightDp(
        availableHeightDp: Float,
        verticalMarginDp: Float = MODAL_VERTICAL_MARGIN_DP,
        portraitCapDp: Float = PORTRAIT_MODAL_CAP_DP
    ): Float {
        if (availableHeightDp <= 0f) return 0f
        val usable = (availableHeightDp - verticalMarginDp.coerceAtLeast(0f)).coerceAtLeast(0f)
        return minOf(usable, portraitCapDp)
    }
}
