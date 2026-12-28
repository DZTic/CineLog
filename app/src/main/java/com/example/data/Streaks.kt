package com.example.data

import java.util.TimeZone

private const val DAY_MS = 24L * 60 * 60 * 1000

/** Calendar day of [timestamp] in [timeZone], as a day count: consecutive days always differ by 1. */
private fun localDay(timestamp: Long, timeZone: TimeZone): Long =
    (timestamp + timeZone.getOffset(timestamp)).floorDiv(DAY_MS)

/**
 * Current and longest run of consecutive calendar days with at least one viewing. The current
 * one only counts if it reaches today or yesterday.
 *
 * Days are compared by calendar date, not by elapsed time: the day of a daylight saving change
 * lasts 23 or 25 hours and used to break the streak (#187).
 */
internal fun computeStreaks(
    timestamps: List<Long>,
    now: Long = System.currentTimeMillis(),
    timeZone: TimeZone = TimeZone.getDefault()
): Pair<Int, Int> {
    val days = timestamps.map { localDay(it, timeZone) }.distinct().sorted()
    if (days.isEmpty()) return 0 to 0
    var current = 1
    var max = 1
    for (i in 1 until days.size) {
        current = if (days[i] - days[i - 1] == 1L) current + 1 else 1
        if (current > max) max = current
    }
    val isActive = localDay(now, timeZone) - days.last() <= 1
    return (if (isActive) current else 0) to max
}
