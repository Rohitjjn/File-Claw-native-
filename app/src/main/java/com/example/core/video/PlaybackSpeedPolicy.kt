package com.example.core.video

/** Pure-Kotlin speed, pitch-preserved long-press boost, and debounce release policy. */
object PlaybackSpeedPolicy {
    val CHIP_SPEEDS: List<Float> = listOf(0.25f, 0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 3.0f)
    const val DEFAULT_SPEED = 1.0f
    const val BOOST_SPEED = 2.0f
    const val BOOST_PITCH = 1.0f
    const val BOOST_RELEASE_DEBOUNCE_MS = 150L

    data class SpeedSpec(
        val speed: Float,
        val pitch: Float
    )

    fun boostSpec(): SpeedSpec = SpeedSpec(speed = BOOST_SPEED, pitch = BOOST_PITCH)

    fun restoreSpec(userSpeed: Float): SpeedSpec =
        SpeedSpec(speed = sanitizeSpeed(userSpeed), pitch = BOOST_PITCH)

    fun sanitizeSpeed(speed: Float): Float =
        speed.coerceIn(CHIP_SPEEDS.first(), CHIP_SPEEDS.last())

    fun shouldRestoreAfterDebounce(elapsedSinceReleaseMs: Long): Boolean =
        elapsedSinceReleaseMs >= BOOST_RELEASE_DEBOUNCE_MS

    fun isDefaultSpeed(speed: Float): Boolean =
        kotlin.math.abs(sanitizeSpeed(speed) - DEFAULT_SPEED) < 0.001f

    fun secondaryLabel(speed: Float): String? =
        if (isDefaultSpeed(speed)) "Normal" else null

    fun formatChipLabel(speed: Float): String {
        val cleaned = if (speed % 1f == 0f) {
            speed.toInt().toString()
        } else {
            String.format(java.util.Locale.US, "%.2f", speed).trimEnd('0').trimEnd('.')
        }
        return "${cleaned}x"
    }
}
