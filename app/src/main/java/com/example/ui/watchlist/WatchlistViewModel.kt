package com.example.ui.watchlist

import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.*
import com.example.ui.CachedSaga
import com.example.ui.CollectionViewMode
import com.example.ui.WatchlistSortOrder
import com.example.ui.components.GroupedDisplay
import com.example.ui.components.groupBySaga
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

@Immutable
data class WatchlistUiState(
    val isLoading: Boolean = true,
    val totalUnwatchedCount: Int = 0,
    val filteredCount: Int = 0,
    val availableGenres: List<String> = emptyList(),
    val availableYears: List<String> = emptyList(),
    val categoryCounts: Map<TitleType, Int> = emptyMap(),
    val displayItemsByType: Map<TitleType, List<GroupedDisplay<DbWatchlist>>> = emptyMap(),
    val unwatchedEntries: List<DbWatchlist> = emptyList()
) {
    val isWatchlistEmpty: Boolean get() = !isLoading && totalUnwatchedCount == 0
    val isFilteredEmpty: Boolean get() = !isLoading && totalUnwatchedCount > 0 && filteredCount == 0
}

private data class FilterSortParams(
    val query: String,
    val sort: WatchlistSortOrder,
    val typeFilter: TitleType?,
    val genreFilter: String?,
    val yearFilter: String?
)

class WatchlistViewModel(
    private val repository: Repository,
    private val preferenceManager: PreferenceManager,
    private val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default,
    sharingStarted: SharingStarted = SharingStarted.WhileSubscribed(5000)
) : ViewModel() {
    private val tag = "WatchlistViewModel"

    // Null until Room has answered, so that uiState keeps isLoading until then (#180).
    val allWatchlist: StateFlow<List<DbWatchlist>?> = repository.allWatchlist
        .stateIn(viewModelScope, sharingStarted, null)

    val collectionCache: StateFlow<Map<String, CachedSaga>> = repository.collectionCache
        .map { list -> list.associate { it.titleId to CachedSaga(it.collectionId, it.collectionName, it.collectionPosterUrl) } }
        .stateIn(viewModelScope, sharingStarted, emptyMap())

    private val _watchlistViewMode = MutableStateFlow(
        runCatching { CollectionViewMode.valueOf(preferenceManager.getWatchlistViewMode()) }
            .getOrDefault(CollectionViewMode.GRID)
    )
    val watchlistViewMode: StateFlow<CollectionViewMode> = _watchlistViewMode.asStateFlow()

    fun setWatchlistViewMode(mode: CollectionViewMode) {
        _watchlistViewMode.value = mode
        viewModelScope.launch(Dispatchers.IO) { preferenceManager.updateWatchlistViewMode(mode.name) }
    }

    private val _searchQuery = MutableStateFlow("")

    /** Text of the search field: Compose state, so that no character is lost (#174). */
    val searchQuery: String get() = searchText.value
    private val searchText = mutableStateOf("")

    fun setSearchQuery(query: String) {
        searchText.value = query
        _searchQuery.value = query
    }

    private val _watchlistCollapsedCategories = MutableStateFlow(
        preferenceManager.getWatchlistCollapsedCategories()
    )
    val watchlistCollapsedCategories: StateFlow<Set<String>> = _watchlistCollapsedCategories.asStateFlow()

    fun toggleWatchlistCategoryCollapsed(categoryKey: String) {
        val updated = _watchlistCollapsedCategories.value.toMutableSet().apply {
            if (!add(categoryKey)) remove(categoryKey)
        }
        _watchlistCollapsedCategories.value = updated
        viewModelScope.launch(Dispatchers.IO) { preferenceManager.updateWatchlistCollapsedCategories(updated) }
    }

    private val _watchlistSort = MutableStateFlow(
        runCatching { WatchlistSortOrder.valueOf(preferenceManager.getWatchlistSort()) }
            .getOrDefault(WatchlistSortOrder.DATE_ADDED)
    )
    val watchlistSort: StateFlow<WatchlistSortOrder> = _watchlistSort.asStateFlow()

    fun setWatchlistSort(sort: WatchlistSortOrder) {
        _watchlistSort.value = sort
        viewModelScope.launch(Dispatchers.IO) { preferenceManager.updateWatchlistSort(sort.name) }
    }

    private val _watchlistTypeFilter = MutableStateFlow(
        preferenceManager.getWatchlistTypeFilter()
            .takeIf { it.isNotBlank() }
            ?.let { TitleType.parseOrNull(it) }
    )
    val watchlistTypeFilter: StateFlow<TitleType?> = _watchlistTypeFilter.asStateFlow()

    fun setWatchlistTypeFilter(type: TitleType?) {
        _watchlistTypeFilter.value = type
        viewModelScope.launch(Dispatchers.IO) { preferenceManager.updateWatchlistTypeFilter(type?.name ?: "") }
    }

    private val _watchlistGenreFilter = MutableStateFlow(
        preferenceManager.getWatchlistGenreFilter().takeIf { it.isNotBlank() }
    )
    val watchlistGenreFilter: StateFlow<String?> = _watchlistGenreFilter.asStateFlow()

    fun setWatchlistGenreFilter(genre: String?) {
        _watchlistGenreFilter.value = genre
        viewModelScope.launch(Dispatchers.IO) { preferenceManager.updateWatchlistGenreFilter(genre ?: "") }
    }

    private val _watchlistYearFilter = MutableStateFlow(
        preferenceManager.getWatchlistYearFilter().takeIf { it.isNotBlank() }
    )
    val watchlistYearFilter: StateFlow<String?> = _watchlistYearFilter.asStateFlow()

    fun setWatchlistYearFilter(year: String?) {
        _watchlistYearFilter.value = year
        viewModelScope.launch(Dispatchers.IO) { preferenceManager.updateWatchlistYearFilter(year ?: "") }
    }

    init {
        // Created before DataStore's first read: the getters returned defaults, read again (#140).
        if (!preferenceManager.isLoaded) viewModelScope.launch {
            preferenceManager.awaitLoaded()
            _watchlistViewMode.value = runCatching { CollectionViewMode.valueOf(preferenceManager.getWatchlistViewMode()) }
                .getOrDefault(CollectionViewMode.GRID)
            _watchlistCollapsedCategories.value = preferenceManager.getWatchlistCollapsedCategories()
            _watchlistSort.value = runCatching { WatchlistSortOrder.valueOf(preferenceManager.getWatchlistSort()) }
                .getOrDefault(WatchlistSortOrder.DATE_ADDED)
            _watchlistTypeFilter.value = preferenceManager.getWatchlistTypeFilter()
                .takeIf { it.isNotBlank() }?.let { TitleType.parseOrNull(it) }
            _watchlistGenreFilter.value = preferenceManager.getWatchlistGenreFilter().takeIf { it.isNotBlank() }
            _watchlistYearFilter.value = preferenceManager.getWatchlistYearFilter().takeIf { it.isNotBlank() }
        }
    }

    val watchlistHasActiveFilters: Flow<Boolean> = combine(
        _watchlistTypeFilter, _watchlistGenreFilter, _watchlistYearFilter, _searchQuery
    ) { type, genre, year, search ->
        type != null || genre != null || year != null || search.isNotBlank()
    }

    fun clearWatchlistFilters() {
        setSearchQuery("")
        setWatchlistTypeFilter(null)
        setWatchlistGenreFilter(null)
        setWatchlistYearFilter(null)
    }

    private val filterSortParams: Flow<FilterSortParams> = combine(
        _searchQuery,
        _watchlistSort,
        _watchlistTypeFilter,
        _watchlistGenreFilter,
        _watchlistYearFilter
    ) { query, sort, type, genre, year ->
        FilterSortParams(query, sort, type, genre, year)
    }

    val uiState: StateFlow<WatchlistUiState> = combine(
        allWatchlist.filterNotNull(),
        repository.watchedTitleIds,
        collectionCache,
        filterSortParams
    ) { rawWatchlist, watchedTitleIds, cache, params ->
        computeWatchlistUiState(rawWatchlist, watchedTitleIds, cache, params)
    }
        .flowOn(defaultDispatcher)
        .stateIn(
            scope = viewModelScope,
            started = sharingStarted,
            initialValue = WatchlistUiState(isLoading = true)
        )

    private fun computeWatchlistUiState(
        rawWatchlist: List<DbWatchlist>,
        watchedTitleIds: Set<String>,
        cache: Map<String, CachedSaga>,
        params: FilterSortParams
    ): WatchlistUiState {
        val backfilledWatchlist = rawWatchlist.map { entry ->
            if (entry.collectionId == null) {
                cache[entry.titleId]?.let { cached ->
                    entry.copy(
                        collectionId = cached.collectionId,
                        collectionName = cached.collectionName,
                        collectionPosterUrl = cached.posterUrl
                    )
                } ?: entry
            } else {
                entry
            }
        }

        val watchedFiltered = backfilledWatchlist.filter { it.titleId !in watchedTitleIds }

        val typeScopedEntries = watchedFiltered.filter { entry ->
            params.typeFilter == null ||
                TitleType.fromDb(entry.titleType) == params.typeFilter
        }
        val availableGenres = typeScopedEntries
            .flatMap { it.titleGenres?.split(",")?.map(String::trim) ?: emptyList() }
            .filter(String::isNotBlank)
            .distinct()
            .sorted()

        val availableYears = typeScopedEntries
            // Not "N/A", which sorted above every real year (#186).
            .mapNotNull { entry -> entry.titleYear?.takeIf { it.toIntOrNull() != null } }
            .distinct()
            .sortedDescending()

        val trimmedQuery = params.query.trim()
        val hasQuery = trimmedQuery.isNotBlank()

        val filteredWatchlist = watchedFiltered.filter { entry ->
            val matchesType = params.typeFilter == null ||
                TitleType.fromDb(entry.titleType) == params.typeFilter
            val matchesGenre = params.genreFilter == null ||
                entry.titleGenres?.split(",")?.any { it.trim() == params.genreFilter } == true
            val matchesYear = params.yearFilter == null || entry.titleYear == params.yearFilter
            val matchesQuery = !hasQuery ||
                entry.titleName.contains(trimmedQuery, ignoreCase = true) ||
                entry.collectionName?.contains(trimmedQuery, ignoreCase = true) == true
            matchesType && matchesGenre && matchesYear && matchesQuery
        }

        val groupedWatchlist = filteredWatchlist.groupBy {
            TitleType.fromDb(it.titleType)
        }
        val categoryCounts = groupedWatchlist.mapValues { (_, items) -> items.size }

        val displayItemsByType = groupedWatchlist.mapValues { (_, items) ->
            val grouped = items.groupBySaga(
                titleId = { it.titleId },
                collectionId = { it.collectionId },
                collectionName = { it.collectionName },
                posterUrl = { it.collectionPosterUrl }
            )
            when (params.sort) {
                WatchlistSortOrder.DATE_ADDED ->
                    grouped.sortedByDescending { display ->
                        when (display) {
                            is GroupedDisplay.Single -> display.item.dateAdded
                            is GroupedDisplay.Grouped -> display.group.items.maxOf { it.dateAdded }
                        }
                    }
                WatchlistSortOrder.TITLE_AZ ->
                    grouped.sortedBy { display ->
                        when (display) {
                            is GroupedDisplay.Single -> display.item.titleName.lowercase()
                            is GroupedDisplay.Grouped -> display.group.collectionName.lowercase()
                        }
                    }
                WatchlistSortOrder.RELEASE_YEAR ->
                    grouped.sortedByDescending { display ->
                        when (display) {
                            is GroupedDisplay.Single -> display.item.titleYear?.toIntOrNull() ?: Int.MIN_VALUE
                            is GroupedDisplay.Grouped ->
                                display.group.items.mapNotNull { it.titleYear?.toIntOrNull() }.maxOrNull() ?: Int.MIN_VALUE
                        }
                    }
                WatchlistSortOrder.COMMUNITY_RATING ->
                    grouped.sortedByDescending { display ->
                        when (display) {
                            is GroupedDisplay.Single -> display.item.titleVoteAverage ?: Float.MIN_VALUE
                            is GroupedDisplay.Grouped ->
                                display.group.items.mapNotNull { it.titleVoteAverage }.maxOrNull() ?: Float.MIN_VALUE
                        }
                    }
            }
        }

        return WatchlistUiState(
            isLoading = false,
            totalUnwatchedCount = watchedFiltered.size,
            filteredCount = filteredWatchlist.size,
            availableGenres = availableGenres,
            availableYears = availableYears,
            categoryCounts = categoryCounts,
            displayItemsByType = displayItemsByType,
            unwatchedEntries = watchedFiltered
        )
    }

    // Both only touched from the main thread.
    private val attemptedBackfills = mutableSetOf<String>()
    private val failedBackfills = mutableSetOf<String>()

    /** Loads the metadata missing from [entries], once per title until [refreshWatchlist]. */
    fun backfillWatchlistMetadata(entries: List<DbWatchlist>): Job? {
        val missing = entries
            .filter { (it.titleYear == null || it.titleYear == Repository.UNKNOWN_YEAR) && attemptedBackfills.add(it.titleId) }
            .map { it.titleId }
        if (missing.isEmpty()) return null
        return viewModelScope.launch {
            try {
                failedBackfills += repository.backfillWatchlistMetadata(missing)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                failedBackfills += missing
                Log.e(tag, "Error backfilling watchlist metadata: ${e.localizedMessage}")
            }
        }
    }

    fun removeFromWatchlist(titleId: String) {
        viewModelScope.launch {
            try {
                repository.removeFromWatchlist(titleId)
            } catch (e: Exception) {
                Log.e(tag, "Error removing from watchlist: ${e.localizedMessage}")
            }
        }
    }

    /** Puts back an entry removed by mistake, with its original date and metadata (#182). */
    fun restoreToWatchlist(entry: DbWatchlist) {
        viewModelScope.launch {
            try {
                repository.addToWatchlist(entry)
            } catch (e: Exception) {
                Log.e(tag, "Error restoring to watchlist: ${e.localizedMessage}")
            }
        }
    }

    private val _watchlistRefreshing = MutableStateFlow(false)
    val watchlistRefreshing: StateFlow<Boolean> = _watchlistRefreshing.asStateFlow()

    /** Retries the metadata that could not be loaded, e.g. while offline (#186). */
    fun refreshWatchlist() {
        if (_watchlistRefreshing.value) return
        _watchlistRefreshing.value = true
        viewModelScope.launch {
            try {
                attemptedBackfills -= failedBackfills
                failedBackfills.clear()
                val backfill = backfillWatchlistMetadata(uiState.value.unwatchedEntries)
                // Long enough for the pull indicator to be seen when there is nothing to load.
                delay(REFRESH_INDICATOR_MIN_MS)
                // A large import takes minutes with the API quotas: it goes on in the background.
                withTimeoutOrNull(REFRESH_INDICATOR_MAX_MS) { backfill?.join() }
            } finally {
                _watchlistRefreshing.value = false
            }
        }
    }

    private companion object {
        const val REFRESH_INDICATOR_MIN_MS = 600L
        const val REFRESH_INDICATOR_MAX_MS = 10_000L
    }
}
