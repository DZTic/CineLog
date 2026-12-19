package com.example.data

import androidx.compose.runtime.Immutable
import java.util.Calendar

/** One calendar month of the Profile charts; [month] is 0-based like [Calendar.MONTH]. */
@Immutable
data class MonthPoint(
    val year: Int,
    val month: Int,
    val count: Int,
    /** Average rating of the month's logs, 0 when there is none. */
    val averageScore: Float
) {
    /** Noon on the 1st of the month: a safe timestamp to format the month's name. */
    val timestamp: Long
        get() = Calendar.getInstance().apply {
            clear()
            set(year, month, 1, 12, 0)
        }.timeInMillis
}

/**
 * The last [months] calendar months up to the one containing [now], oldest first. Logs are
 * bucketed by (year, month): May 2025 no longer lands in the May 2026 bar (#164).
 */
fun buildMonthlySeries(
    logs: List<DbLogEntry>,
    months: Int,
    now: Long = System.currentTimeMillis()
): List<MonthPoint> {
    val cal = Calendar.getInstance()
    val logsByYearMonth = logs.groupBy { log ->
        cal.timeInMillis = log.dateVue
        cal.get(Calendar.YEAR) to cal.get(Calendar.MONTH)
    }
    // Start from the 1st so going back a month never skips one (31 March − 1 month).
    cal.timeInMillis = now
    cal.set(Calendar.DAY_OF_MONTH, 1)
    cal.add(Calendar.MONTH, -(months - 1))
    return List(months) {
        val year = cal.get(Calendar.YEAR)
        val month = cal.get(Calendar.MONTH)
        val monthLogs = logsByYearMonth[year to month].orEmpty()
        cal.add(Calendar.MONTH, 1)
        MonthPoint(
            year = year,
            month = month,
            count = monthLogs.size,
            averageScore = if (monthLogs.isEmpty()) 0f else monthLogs.map { it.note }.average().toFloat()
        )
    }
}
