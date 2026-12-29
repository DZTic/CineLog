package com.example.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #168: viewings without a rating count as viewings, never as a zero in an average. */
class UnratedLogsTest {

    private val now = System.currentTimeMillis()

    private fun log(note: Float) = DbLogEntry(
        titleId = "movie_1", titleType = "FILM", titleName = "T", titlePosterUrl = null,
        dateVue = now, note = note, critique = "", revisionnage = false, spoiler = false
    )

    @Test
    fun averages_ignoreUnratedLogs() {
        assertEquals(4f, listOf(log(3f), log(UNRATED), log(5f)).averageNote())
        assertEquals(UNRATED, listOf(log(UNRATED)).averageNote())
        assertEquals(UNRATED, emptyList<DbLogEntry>().averageNote())
        assertFalse(log(UNRATED).isRated)
        assertTrue(log(0.5f).isRated)
    }

    @Test
    fun monthlySeries_countsUnratedLogsWithoutAveragingThem() {
        val month = buildMonthlySeries(listOf(log(4f), log(UNRATED)), months = 1, now = now).single()

        assertEquals(2, month.count)
        assertEquals(4f, month.averageScore)
    }
}
