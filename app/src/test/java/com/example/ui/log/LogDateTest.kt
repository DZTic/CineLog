package com.example.ui.log

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/** #168: a viewing cannot be dated in the future; the picked day is the same in every time zone. */
class LogDateTest {

    private val zones = listOf("UTC", "Europe/Paris", "Pacific/Kiritimati", "Pacific/Pago_Pago").map(TimeZone::getTimeZone)

    private fun at(zone: TimeZone, year: Int, month: Int, day: Int, hour: Int = 0) =
        Calendar.getInstance(zone).apply { clear(); set(year, month, day, hour, 0) }.timeInMillis

    private val utc = TimeZone.getTimeZone("UTC")

    @Test
    fun aLocalDay_isShownAsTheSameDay() = zones.forEach { zone ->
        for (hour in listOf(0, 12, 23)) {
            assertEquals(zone.id, at(utc, 2026, Calendar.MAY, 9), localDayToUtcMidnight(at(zone, 2026, Calendar.MAY, 9, hour), zone))
        }
    }

    @Test
    fun aPickedDay_keepsTheTimeOfDay() = zones.forEach { zone ->
        assertEquals(
            zone.id,
            at(zone, 2026, Calendar.MAY, 1, 21),
            withPickedDay(
                current = at(zone, 2026, Calendar.MAY, 31, 21),
                pickedUtcMidnight = at(utc, 2026, Calendar.MAY, 1),
                now = at(zone, 2026, Calendar.JUNE, 1),
                timeZone = zone
            )
        )
    }

    @Test
    fun today_isNeverLaterThanNow() = zones.forEach { zone ->
        val now = at(zone, 2026, Calendar.MAY, 9, 10)
        assertEquals(
            zone.id,
            now,
            withPickedDay(
                current = at(zone, 2026, Calendar.MAY, 2, 21),
                pickedUtcMidnight = at(utc, 2026, Calendar.MAY, 9),
                now = now,
                timeZone = zone
            )
        )
    }
}
