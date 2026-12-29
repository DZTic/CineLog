package com.example.ui.log

import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import com.example.data.CineTitle
import com.example.data.DbLogEntry
import com.example.data.TitleType
import java.util.Calendar
import java.util.TimeZone

/**
 * Keeps the log sheet open across a rotation or the death of the process (#168). Only what the
 * sheet uses is saved: the title restored here must not feed anything else.
 */
val LogTitleSaver: Saver<CineTitle?, Any> = listSaver(
    save = { title ->
        if (title == null) emptyList()
        else listOf(
            title.id, title.type.name, title.title, title.year, title.posterUrl,
            title.collectionId, title.collectionName, title.collectionPosterUrl
        )
    },
    restore = { saved ->
        if (saved.isEmpty()) null
        else CineTitle(
            id = saved[0] as String,
            type = TitleType.fromDb(saved[1] as String),
            title = saved[2] as String,
            year = saved[3] as String,
            posterUrl = saved[4] as String?,
            synopsis = "",
            genres = emptyList(),
            voteAverage = 0f,
            collectionId = saved[5] as Int?,
            collectionName = saved[6] as String?,
            collectionPosterUrl = saved[7] as String?
        )
    }
)

/** The entry being edited, saved with [LogTitleSaver]. */
val LogEntrySaver: Saver<DbLogEntry?, Any> = listSaver(
    save = { log ->
        if (log == null) emptyList()
        else listOf(
            log.id, log.titleId, log.titleType, log.titleName, log.titlePosterUrl, log.dateVue,
            log.note, log.critique, log.revisionnage, log.spoiler,
            log.collectionId, log.collectionName, log.collectionPosterUrl
        )
    },
    restore = { saved ->
        if (saved.isEmpty()) null
        else DbLogEntry(
            id = saved[0] as Int,
            titleId = saved[1] as String,
            titleType = saved[2] as String,
            titleName = saved[3] as String,
            titlePosterUrl = saved[4] as String?,
            dateVue = saved[5] as Long,
            note = saved[6] as Float,
            critique = saved[7] as String,
            revisionnage = saved[8] as Boolean,
            spoiler = saved[9] as Boolean,
            collectionId = saved[10] as Int?,
            collectionName = saved[11] as String?,
            collectionPosterUrl = saved[12] as String?
        )
    }
)

/** The Material date picker describes a day by its midnight in UTC, whatever the time zone. */
internal fun localDayToUtcMidnight(timestamp: Long, timeZone: TimeZone = TimeZone.getDefault()): Long {
    val local = Calendar.getInstance(timeZone).apply { timeInMillis = timestamp }
    return Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        clear()
        set(local.get(Calendar.YEAR), local.get(Calendar.MONTH), local.get(Calendar.DAY_OF_MONTH))
    }.timeInMillis
}

/** Moves [current] to the picked day, keeping its time of day but never going past [now]. */
internal fun withPickedDay(
    current: Long,
    pickedUtcMidnight: Long,
    now: Long = System.currentTimeMillis(),
    timeZone: TimeZone = TimeZone.getDefault()
): Long {
    val picked = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = pickedUtcMidnight }
    return Calendar.getInstance(timeZone).apply {
        timeInMillis = current
        set(picked.get(Calendar.YEAR), picked.get(Calendar.MONTH), picked.get(Calendar.DAY_OF_MONTH))
    }.timeInMillis.coerceAtMost(now)
}
