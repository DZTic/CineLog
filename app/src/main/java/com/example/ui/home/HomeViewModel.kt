package com.example.ui.home

import android.util.Log
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.*
import com.example.ui.CachedSaga
import com.example.ui.CollectionViewMode
import com.example.util.NetworkMonitor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

class HomeViewModel(
    private val repository: Repository,
    private val preferenceManager: PreferenceManager,
    private val networkMonitor: NetworkMonitor? = null,
    defaultDispatcher: CoroutineDispatcher = Dispatchers.Default
) : ViewModel() {
    private val tag = "HomeViewModel"

    private val _searchQuery = MutableStateFlow("")

    /**
     * Text of the search field. Compose state rather than a flow: a field fed by a flow gets its
     * own text back late, and loses characters when typing fast (#174).
     */
    val searchQuery: String get() = searchText.value
    private val searchText = mutableStateOf("")

    fun setSearchQuery(query: String) {
        searchText.value = query
        _searchQuery.value = query
    }

    private val sagaByTitleId: Flow<Map<String, CachedSaga>> = repository.collectionCache
        .map { list -> list.associate { it.titleId to CachedSaga(it.collectionId, it.collectionName, it.collectionPosterUrl) } }
        // Written each time a title is opened, mostly with the same content.
        .distinctUntilChanged()

    private val journal: Flow<HomeJournal> = combine(repository.allLogs, sagaByTitleId, ::buildHomeJournal)
        .flowOn(defaultDispatcher)

    /** Loading until Room has answered: an empty journal is one that really is empty (#180). */
    val uiState: StateFlow<HomeUiState> = combine(
        journal,
        repository.watchlistCount,
        _searchQuery,
        ::buildHomeUiState
    )
        .flowOn(defaultDispatcher)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), HomeUiState())

    val sagaSizeCache: StateFlow<Map<Int, Int>> = repository.sagaSizeCache
        .map { list -> list.associate { it.collectionId to it.totalFilms } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    private val _homeViewMode = MutableStateFlow(
        runCatching { CollectionViewMode.valueOf(preferenceManager.getHomeViewMode()) }
            .getOrDefault(CollectionViewMode.LIST)
    )
    val homeViewMode: StateFlow<CollectionViewMode> = _homeViewMode.asStateFlow()

    fun setHomeViewMode(mode: CollectionViewMode) {
        _homeViewMode.value = mode
        viewModelScope.launch(Dispatchers.IO) { preferenceManager.updateHomeViewMode(mode.name) }
    }

    private val _homeCollapsedCategories = MutableStateFlow(
        preferenceManager.getHomeCollapsedCategories()
    )
    val homeCollapsedCategories: StateFlow<Set<String>> = _homeCollapsedCategories.asStateFlow()

    fun toggleHomeCategoryCollapsed(categoryKey: String) {
        val updated = _homeCollapsedCategories.value.toMutableSet().apply {
            if (!add(categoryKey)) remove(categoryKey)
        }
        _homeCollapsedCategories.value = updated
        viewModelScope.launch(Dispatchers.IO) { preferenceManager.updateHomeCollapsedCategories(updated) }
    }

    // Observed, not read once: the token is saved from the Settings screen (#176).
    // Null until the preferences are read.
    val tmdbApiKey: StateFlow<String?> = preferenceManager.tmdbApiKeyFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val hasDismissedOnboarding: StateFlow<Boolean?> = preferenceManager.hasDismissedOnboardingFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    init {
        // Created before DataStore's first read: the getters returned defaults, read again (#140).
        if (!preferenceManager.isLoaded) viewModelScope.launch {
            preferenceManager.awaitLoaded()
            _homeViewMode.value = runCatching { CollectionViewMode.valueOf(preferenceManager.getHomeViewMode()) }
                .getOrDefault(CollectionViewMode.LIST)
            _homeCollapsedCategories.value = preferenceManager.getHomeCollapsedCategories()
        }
    }

    fun dismissOnboarding() {
        viewModelScope.launch(Dispatchers.IO) { preferenceManager.updateHasDismissedOnboarding(true) }
    }

    private val _trendingFilms = MutableStateFlow<List<CineTitle>>(emptyList())
    val trendingFilms: StateFlow<List<CineTitle>> = _trendingFilms.asStateFlow()

    private val _trendingSeries = MutableStateFlow<List<CineTitle>>(emptyList())
    val trendingSeries: StateFlow<List<CineTitle>> = _trendingSeries.asStateFlow()

    private val _isLoadingSuggestions = MutableStateFlow(false)
    val isLoadingSuggestions: StateFlow<Boolean> = _isLoadingSuggestions.asStateFlow()

    private var suggestionsJob: Job? = null

    init {
        if (networkMonitor != null) {
            viewModelScope.launch {
                networkMonitor.isOnline
                    .drop(1)
                    .filter { it }
                    .collect {
                        if (uiState.value.isJournalEmpty && (_trendingFilms.value.isEmpty() || _trendingSeries.value.isEmpty())) {
                            loadSuggestionsIfNeeded()
                        }
                    }
            }
        }
    }

    fun refreshSuggestions() {
        loadSuggestionsIfNeeded(force = true)
    }

    fun loadSuggestionsIfNeeded(force: Boolean = false) {
        if (!force && (_trendingFilms.value.isNotEmpty() || _trendingSeries.value.isNotEmpty())) return
        if (suggestionsJob?.isActive == true) return

        suggestionsJob = viewModelScope.launch {
            if (!force && repository.hasLogs()) {
                return@launch
            }
            loadSuggestionsInternal()
        }
    }

    private suspend fun loadSuggestionsInternal() {
        _isLoadingSuggestions.value = true
        try {
            coroutineScope {
                val filmsDeferred = async(Dispatchers.IO) { repository.getUnwatchedTrendingOrPopular(TitleType.FILM, 10) }
                val seriesDeferred = async(Dispatchers.IO) { repository.getUnwatchedTrendingOrPopular(TitleType.SERIE, 10) }
                _trendingFilms.value = filmsDeferred.await()
                _trendingSeries.value = seriesDeferred.await()
            }
        } catch (e: Exception) {
            Log.e(tag, "Error loading home suggestions: ${e.localizedMessage}")
        } finally {
            _isLoadingSuggestions.value = false
        }
    }

    /** When each saga's size may be requested again; never while in progress or once known. */
    private val nextSagaSizeRequest = mutableMapOf<Int, Long>()

    /** Called every time a saga scrolls into view: only failures are retried, after a delay (#165). */
    fun ensureSagaSizeLoaded(collectionId: Int) {
        val now = System.currentTimeMillis()
        if (now < (nextSagaSizeRequest[collectionId] ?: 0L)) return
        nextSagaSizeRequest[collectionId] = Long.MAX_VALUE
        viewModelScope.launch {
            val loaded = try {
                repository.ensureSagaSizeCached(collectionId)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.e(tag, "Error caching saga size for $collectionId: ${e.localizedMessage}")
                false
            }
            if (!loaded) nextSagaSizeRequest[collectionId] = now + Repository.FAILED_RETRY_COOLDOWN_MS
        }
    }
}
