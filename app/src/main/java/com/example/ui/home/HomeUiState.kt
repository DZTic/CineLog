package com.example.ui.home

import androidx.compose.runtime.Immutable
import com.example.data.DbLogEntry
import com.example.data.TitleType
import com.example.data.UNRATED
import com.example.data.averageNote
import com.example.ui.CachedSaga
import com.example.ui.components.GroupedDisplay
import com.example.ui.components.groupBySaga

/** What the Home screen shows, computed off the main thread by [HomeViewModel] (#174). */
@Immutable
data class HomeUiState(
    val isLoading: Boolean = true,
    /** Titles, not viewings: a rewatch must not count twice (#165). */
    val watchedCount: Int = 0,
    val averageScore: Float = UNRATED,
    val watchlistCount: Int = 0,
    /** The search [categories] answers, which may lag behind what is being typed. */
    val query: String = "",
    val matchCount: Int = 0,
    val categories: List<HomeCategory> = emptyList()
) {
    val isJournalEmpty: Boolean get() = !isLoading && watchedCount == 0
}

@Immutable
data class HomeCategory(
    val type: TitleType,
    val viewingCount: Int,
    /** Most recently watched first, films of the same saga gathered in one item. */
    val items: List<GroupedDisplay<DbLogEntry>>
)

/** The part that does not depend on the search. */
internal class HomeJournal(
    val logs: List<DbLogEntry>,
    val watchedCount: Int,
    val averageScore: Float
)

private val CATEGORY_ORDER = listOf(TitleType.FILM, TitleType.SERIE, TitleType.ANIME)

/** [logs] are sorted by date, most recent first. */
internal fun buildHomeJournal(logs: List<DbLogEntry>, sagaByTitleId: Map<String, CachedSaga>): HomeJournal =
    HomeJournal(
        // Viewings recorded before their saga was known regroup as soon as it is.
        logs = logs.map { entry ->
            val saga = if (entry.collectionId == null) sagaByTitleId[entry.titleId] else null
            if (saga == null) entry else entry.copy(
                collectionId = saga.collectionId,
                collectionName = saga.collectionName,
                collectionPosterUrl = saga.posterUrl
            )
        },
        watchedCount = logs.distinctBy { it.titleId }.size,
        averageScore = logs.averageNote()
    )

internal fun buildHomeUiState(journal: HomeJournal, watchlistCount: Int, query: String): HomeUiState {
    val text = query.trim()
    val matches = if (text.isEmpty()) journal.logs else journal.logs.filter { entry ->
        entry.titleName.contains(text, ignoreCase = true) ||
            entry.collectionName?.contains(text, ignoreCase = true) == true ||
            entry.critique.contains(text, ignoreCase = true)
    }
    val matchesByType = matches.groupBy { TitleType.fromDb(it.titleType) }
    return HomeUiState(
        isLoading = false,
        watchedCount = journal.watchedCount,
        averageScore = journal.averageScore,
        watchlistCount = watchlistCount,
        query = text,
        matchCount = matches.size,
        categories = CATEGORY_ORDER.mapNotNull { type ->
            matchesByType[type]?.let { HomeCategory(type, it.size, it.toDisplayItems()) }
        }
    )
}

private fun List<DbLogEntry>.toDisplayItems(): List<GroupedDisplay<DbLogEntry>> =
    groupBySaga(
        titleId = { it.titleId },
        collectionId = { it.collectionId },
        collectionName = { it.collectionName },
        posterUrl = { it.collectionPosterUrl }
    ).sortedByDescending { display ->
        when (display) {
            is GroupedDisplay.Single -> display.item.dateVue
            is GroupedDisplay.Grouped -> display.group.items.maxOf { it.dateVue }
        }
    }
