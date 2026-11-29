package com.puneet.friday.actions

import kotlin.math.roundToInt

internal class VolumeRange(private val minimum: Int, private val maximum: Int) {
    private val span = maximum - minimum

    fun levelFor(percent: Int): Int = minimum + (span * percent.toDouble() / 100.0).roundToInt()

    fun adjustedLevel(current: Int, direction: VolumeDirection, percent: Int): Int {
        val currentPercent = percentAt(current)
        val targetPercent = if (direction == VolumeDirection.UP) currentPercent + percent else currentPercent - percent
        return levelFor(targetPercent.coerceIn(0, 100))
    }

    fun percentAt(level: Int): Int = ((level.coerceIn(minimum, maximum) - minimum) * 100.0 / span).roundToInt()
}

/** Stop if a key is ignored, changes another stream or passes the target. */
internal fun stepToVolume(target: Int, read: () -> Int, step: (raise: Boolean, before: Int) -> Boolean) {
    var before = read()
    val raise = target > before
    while (if (raise) before < target else before > target) {
        if (!step(raise, before)) return
        val after = read()
        if (if (raise) after <= before else after >= before) return
        before = after
    }
}
