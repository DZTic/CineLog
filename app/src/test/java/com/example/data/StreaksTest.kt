package com.example.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/** #187: streaks were broken by the 23 h and 25 h days of daylight saving changes. */
class StreaksTest {

    private val paris = TimeZone.getTimeZone("Europe/Paris")

    private fun at(year: Int, month: Int, day: Int, hour: Int = 20): Long =
        Calendar.getInstance(paris).apply {
            clear()
            set(year, month - 1, day, hour, 0)
        }.timeInMillis

    private fun streaks(vararg dates: Long, now: Long) = computeStreaks(dates.toList(), now, paris)

    @Test
    fun switchToSummerTime_keepsTheStreak() {
        // 2026-03-29 lasts 23 h.
        val dates = longArrayOf(at(2026, 3, 28), at(2026, 3, 29), at(2026, 3, 30))
        assertEquals(3 to 3, streaks(*dates, now = at(2026, 3, 30, 22)))
        assertEquals(3 to 3, streaks(*dates, now = at(2026, 3, 31, 1)))
    }

    @Test
    fun switchToWinterTime_keepsTheStreakAliveTheNextDay() {
        // 2026-10-25 lasts 25 h.
        val dates = longArrayOf(at(2026, 10, 24), at(2026, 10, 25))
        assertEquals(2 to 2, streaks(*dates, now = at(2026, 10, 26, 0)))
        assertEquals(2 to 2, streaks(*dates, now = at(2026, 10, 26, 23)))
        assertEquals(0 to 2, streaks(*dates, now = at(2026, 10, 27, 0)))
    }

    @Test
    fun aMissedDay_breaksTheStreak() {
        val dates = longArrayOf(at(2026, 3, 27), at(2026, 3, 28), at(2026, 3, 30))
        assertEquals(1 to 2, streaks(*dates, now = at(2026, 3, 30)))
    }

    @Test
    fun lateAndEarlyViewings_countOnTheirLocalDay() {
        // 23 h then 1 h the next day; several viewings of one day count once.
        val dates = longArrayOf(at(2026, 6, 1, 23), at(2026, 6, 2, 1), at(2026, 6, 2, 21))
        assertEquals(2 to 2, streaks(*dates, now = at(2026, 6, 2, 23)))
    }

    @Test
    fun noViewing_hasNoStreak() {
        assertEquals(0 to 0, streaks(now = at(2026, 6, 1)))
    }
}
