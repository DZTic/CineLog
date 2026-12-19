package com.example.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar

/** #164: months were keyed by their name only, so May 2025 was counted in May 2026. */
class MonthlySeriesTest {

    private fun at(year: Int, month: Int, day: Int): Long =
        Calendar.getInstance().apply { clear(); set(year, month, day, 20, 0) }.timeInMillis

    private fun log(date: Long, note: Float = 4f) = DbLogEntry(
        titleId = "movie_$date", titleType = "FILM", titleName = "T", titlePosterUrl = null,
        dateVue = date, note = note, critique = "", revisionnage = false, spoiler = false
    )

    @Test
    fun sameMonthOfAnotherYearIsNotCounted() {
        val now = at(2026, Calendar.MAY, 15)
        val logs = listOf(
            log(at(2026, Calendar.MAY, 2), note = 5f),
            log(at(2025, Calendar.MAY, 2), note = 1f),
            log(at(2025, Calendar.DECEMBER, 31), note = 3f)
        )

        val series = buildMonthlySeries(logs, months = 6, now = now)

        assertEquals(
            listOf(2025 to Calendar.DECEMBER, 2026 to Calendar.JANUARY, 2026 to Calendar.FEBRUARY,
                2026 to Calendar.MARCH, 2026 to Calendar.APRIL, 2026 to Calendar.MAY),
            series.map { it.year to it.month }
        )
        assertEquals(listOf(1, 0, 0, 0, 0, 1), series.map { it.count })
        assertEquals(5f, series.last().averageScore)
        assertEquals(3f, series.first().averageScore)
    }

    @Test
    fun endOfMonthDoesNotSkipShorterMonths() {
        // 31 March − 1 month used to land on 3 March, leaving February out.
        val series = buildMonthlySeries(emptyList(), months = 3, now = at(2026, Calendar.MARCH, 31))
        assertEquals(listOf(Calendar.JANUARY, Calendar.FEBRUARY, Calendar.MARCH), series.map { it.month })
    }

    @Test
    fun twelveMonthSeriesAveragesPerMonth() {
        val now = at(2026, Calendar.JANUARY, 10)
        val logs = listOf(log(at(2026, Calendar.JANUARY, 1), 2f), log(at(2026, Calendar.JANUARY, 9), 4f))
        val series = buildMonthlySeries(logs, months = 12, now = now)
        assertEquals(12, series.size)
        assertEquals(2025 to Calendar.FEBRUARY, series.first().year to series.first().month)
        assertEquals(3f, series.last().averageScore)
        assertEquals(2, series.last().count)
    }
}
