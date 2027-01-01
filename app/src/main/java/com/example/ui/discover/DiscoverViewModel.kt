package com.example.ui.discover

import android.util.Log
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.LoadState
import androidx.paging.LoadStates
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.map
import com.example.data.*
import com.example.ui.CachedSaga
import com.example.util.NetworkMonitor
import com.example.util.toUserMessageRes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/** What a search was launched for. */
data class SearchRequest(val query: String, val filter: TitleType?)

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class DiscoverViewModel(
    private val repository: Repository,
    private val networkMonitor: NetworkMonitor? = null,
    private val savedStateHandle: SavedStateHandle = SavedStateHandle()
) : ViewModel() {
    private val tag = "DiscoverViewModel"

    private val _discoverLoading = MutableStateFlow(false)
    val discoverLoading: StateFlow<Boolean> = _discoverLoading.asStateFlow()

    private val _animeLoading = MutableStateFlow(false)
    val animeLoading: StateFlow<Boolean> = _animeLoading.asStateFlow()

    /** String resource describing the last failed load. */
    private val _discoverError = MutableStateFlow<Int?>(null)
    val discoverError: StateFlow<Int?> = _discoverError.asStateFlow()

    private val _trendingFilms = MutableStateFlow<List<CineTitle>>(emptyList())
    val trendingFilms: StateFlow<List<CineTitle>> = _trendingFilms.asStateFlow()

    private val _trendingSeries = MutableStateFlow<List<CineTitle>>(emptyList())
    val trendingSeries: StateFlow<List<CineTitle>> = _trendingSeries.asStateFlow()

    private val _topAnime = MutableStateFlow<List<CineTitle>>(emptyList())
    val topAnime: StateFlow<List<CineTitle>> = _topAnime.asStateFlow()

    // Both also in the SavedStateHandle: they were lost with the process (#178).
    private val _searchQuery = MutableStateFlow(savedStateHandle[KEY_QUERY] ?: "")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _selectedFilter = MutableStateFlow(
        savedStateHandle.get<String>(KEY_FILTER)?.let { TitleType.parseOrNull(it) }
    )
    val selectedFilter: StateFlow<TitleType?> = _selectedFilter.asStateFlow()

    val watchlistTitleIds: StateFlow<Set<String>> = repository.watchlistTitleIds
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    val watchedTitleIds: StateFlow<Set<String>> = repository.watchedTitleIds
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    val collectionCache: StateFlow<Map<String, CachedSaga>> = repository.collectionCache
        .map { list -> list.associate { it.titleId to CachedSaga(it.collectionId, it.collectionName, it.collectionPosterUrl) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    /**
     * The request [searchPagingFlow] currently answers. While it differs from what is typed, the
     * results on screen are not those of the typed text, and an empty list means nothing.
     */
    private val _settledSearch = MutableStateFlow<SearchRequest?>(null)
    val settledSearch: StateFlow<SearchRequest?> = _settledSearch.asStateFlow()

    val searchPagingFlow: Flow<PagingData<CineTitle>> = combine(_searchQuery, _selectedFilter) { query, filter ->
        SearchRequest(query.trim(), filter)
    }
        .debounce(350)
        // "star" then "star ": same request, already answered (#178).
        .distinctUntilChanged()
        .flatMapLatest { request ->
            val (query, filter) = request
            val results = if (query.length < 2) {
                emptyFlow()
            } else {
                Pager(
                    config = PagingConfig(pageSize = 20, enablePlaceholders = false),
                    pagingSourceFactory = { SearchPagingSource(repository, query, filter) }
                ).flow.map { pagingData ->
                    val cache = collectionCache.value
                    pagingData.map { title ->
                        if (title.collectionId == null) {
                            val cached = cache[title.id]
                            if (cached != null) {
                                title.copy(
                                    collectionId = cached.collectionId,
                                    collectionName = cached.collectionName,
                                    collectionPosterUrl = cached.posterUrl
                                )
                            } else title
                        } else title
                    }
                }
            }
            // Drops the previous results first, so they are never taken for the new ones.
            results.onStart {
                emit(PagingData.empty(sourceLoadStates = SEARCH_STARTING))
                _settledSearch.value = request
            }
        }
        .cachedIn(viewModelScope)

    val discoverPagingFlow: Flow<PagingData<CineTitle>> = _selectedFilter
        .flatMapLatest { filter ->
            if (filter == null) {
                flowOf(PagingData.empty())
            } else {
                Pager(
                    config = PagingConfig(pageSize = 20, enablePlaceholders = false),
                    pagingSourceFactory = { DiscoverPagingSource(repository, filter) }
                ).flow
            }
        }
        .cachedIn(viewModelScope)

    // Declared before init: the first load may already use them while the constructor runs.
    private var discoverJob: Job? = null
    private var animeJob: Job? = null

    /** Types whose carousel shows titles bundled in the app, because every source failed. */
    private val bundledTypes = ConcurrentHashMap.newKeySet<TitleType>()

    init {
        loadDiscoverContent()
        if (networkMonitor != null) {
            viewModelScope.launch {
                networkMonitor.isOnline
                    .drop(1)
                    .filter { it }
                    .collect {
                        // Coming back online must not reload what is already there (#178).
                        if (tmdbNeedsReload()) loadFilmsAndSeries()
                        if (animeNeedsReload()) loadAnime()
                    }
            }
        }
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
        savedStateHandle[KEY_QUERY] = query
    }

    fun setFilter(filter: TitleType?) {
        _selectedFilter.value = filter
        savedStateHandle[KEY_FILTER] = filter?.name
    }

    private fun tmdbNeedsReload(): Boolean =
        _discoverError.value != null || _discoverLoading.value ||
            _trendingFilms.value.isEmpty() || _trendingSeries.value.isEmpty() ||
            TitleType.FILM in bundledTypes || TitleType.SERIE in bundledTypes

    private fun animeNeedsReload(): Boolean =
        _animeLoading.value || _topAnime.value.isEmpty() || TitleType.ANIME in bundledTypes

    private suspend fun loadTitles(type: TitleType): List<CineTitle> {
        var usedBundledTitles = false
        val titles = repository.getUnwatchedTrendingOrPopular(type, 20, onFallback = { usedBundledTitles = true })
        if (usedBundledTitles) bundledTypes += type else bundledTypes -= type
        return titles
    }

    /**
     * Films et séries (TMDB) pilotent le squelette plein écran ; les animes (Jikan, souvent
     * lent ou injoignable) se chargent à part via [animeLoading] pour ne pas bloquer l'écran.
     */
    fun loadDiscoverContent() {
        loadFilmsAndSeries()
        loadAnime()
    }

    private fun loadAnime() {
        animeJob?.cancel()
        _animeLoading.value = true
        animeJob = viewModelScope.launch {
            try {
                _topAnime.value = loadTitles(TitleType.ANIME)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(tag, "Error loading top anime: ${e.localizedMessage}")
            } finally {
                // A job replaced by a newer one must not end its loading state.
                if (coroutineContext.isActive) _animeLoading.value = false
            }
        }
    }

    private fun loadFilmsAndSeries() {
        discoverJob?.cancel()
        _discoverError.value = null
        _discoverLoading.value = true
        discoverJob = viewModelScope.launch {
            try {
                coroutineScope {
                    launch { _trendingFilms.value = loadTitles(TitleType.FILM) }
                    launch { _trendingSeries.value = loadTitles(TitleType.SERIE) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(tag, "Error loading discover content: ${e.localizedMessage}")
                _discoverError.value = e.toUserMessageRes()
            } finally {
                if (coroutineContext.isActive) _discoverLoading.value = false
            }
        }
    }

    fun performSearch(query: String, filter: TitleType? = null) {
        setSearchQuery(query)
        setFilter(filter)
    }

    private companion object {
        const val KEY_QUERY = "discover_query"
        const val KEY_FILTER = "discover_filter"
        val SEARCH_STARTING = LoadStates(
            refresh = LoadState.Loading,
            prepend = LoadState.NotLoading(endOfPaginationReached = false),
            append = LoadState.NotLoading(endOfPaginationReached = false)
        )
    }
}
