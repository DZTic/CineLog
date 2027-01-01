package com.example.ui.detail

import com.example.util.toUserMessageRes
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

class DetailViewModel(
    private val repository: Repository,
    private val preferenceManager: PreferenceManager? = null
) : ViewModel() {
    private val tag = "DetailViewModel"

    private val _detailLoading = MutableStateFlow(true)
    val detailLoading: StateFlow<Boolean> = _detailLoading.asStateFlow()

    /** String resource describing the last loading failure (#155: no raw exception text). */
    private val _detailError = MutableStateFlow<Int?>(null)
    val detailError: StateFlow<Int?> = _detailError.asStateFlow()

    private val _currentTitle = MutableStateFlow<CineTitle?>(null)
    val currentTitle: StateFlow<CineTitle?> = _currentTitle.asStateFlow()

    private val _currentTitleLogs = MutableStateFlow<List<DbLogEntry>>(emptyList())
    val currentTitleLogs: StateFlow<List<DbLogEntry>> = _currentTitleLogs.asStateFlow()

    private val _collectionTitles = MutableStateFlow<List<CineTitle>>(emptyList())
    val collectionTitles: StateFlow<List<CineTitle>> = _collectionTitles.asStateFlow()

    /** Saga titles "Tout ajouter" would add: neither watched nor in the watchlist yet (#166). */
    val collectionTitlesToAdd: StateFlow<List<CineTitle>> =
        combine(
            _collectionTitles, repository.watchlistTitleIds, repository.watchedTitleIds
        ) { titles, watchlistIds, watchedIds ->
            titles.filterNot { it.id in watchlistIds || it.id in watchedIds }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _currentSeasonProgress = MutableStateFlow<Map<Int, SeasonStatus>>(emptyMap())
    val currentSeasonProgress: StateFlow<Map<Int, SeasonStatus>> = _currentSeasonProgress.asStateFlow()

    private val loadedTitleId = MutableStateFlow<String?>(null)

    @OptIn(ExperimentalCoroutinesApi::class)
    val isInWatchlist: StateFlow<Boolean> = loadedTitleId
        .flatMapLatest { id -> if (id == null) flowOf(false) else repository.isInWatchlist(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val allCustomLists: StateFlow<List<DbCustomList>> = repository.allCustomLists
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private var loadJob: Job? = null
    private var collectionJob: Job? = null

    /**
     * Called each time the screen is shown: coming back to it or rotating keeps what is already
     * there, and so the scroll position, instead of starting over (#167). Only an error is retried.
     */
    fun loadTitleDetail(titleId: String) {
        if (titleId == loadedTitleId.value && _detailError.value == null) {
            _currentTitle.value?.let(::loadCollectionIfMissing)
            return
        }
        loadedTitleId.value = titleId
        loadJob?.cancel()
        collectionJob?.cancel()

        // Before launching: a second tap on "retry" must already see the load in progress.
        _detailLoading.value = true
        _detailError.value = null
        _currentTitle.value = null
        _collectionTitles.value = emptyList()
        _currentTitleLogs.value = emptyList()
        _currentSeasonProgress.value = emptyMap()

        loadJob = viewModelScope.launch {
            val detail = try {
                repository.getTitleDetail(titleId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(tag, "Error loading title detail: ${e.localizedMessage}")
                _detailError.value = e.toUserMessageRes()
                _detailLoading.value = false
                return@launch
            }
            _currentTitle.value = detail
            _detailLoading.value = false
            loadCollectionIfMissing(detail)

            // Children of this job: replaced together with the title they belong to.
            launch { repository.getLogsForTitle(titleId).collect { _currentTitleLogs.value = it } }
            if (detail.seasons.isNotEmpty()) {
                launch {
                    repository.getSeasonProgressForTitle(titleId).collect { progress ->
                        _currentSeasonProgress.value = progress.associate { entry ->
                            entry.seasonNumber to (
                                try {
                                    SeasonStatus.valueOf(entry.status)
                                } catch (e: Exception) {
                                    SeasonStatus.NOT_WATCHED
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    /** The saga is secondary: its failure is silent, so it is tried again on the next visit. */
    private fun loadCollectionIfMissing(title: CineTitle) {
        val collectionId = title.collectionId ?: return
        if (_collectionTitles.value.isNotEmpty() || collectionJob?.isActive == true) return
        collectionJob = viewModelScope.launch {
            try {
                _collectionTitles.value = repository.getCollectionTitles(collectionId, excludeTitleId = title.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(tag, "Error loading collection $collectionId: ${e.localizedMessage}")
            }
        }
    }

    fun toggleWatchlist(
        titleId: String,
        type: TitleType,
        name: String,
        posterUrl: String?,
        collectionId: Int? = null,
        collectionName: String? = null,
        collectionPosterUrl: String? = null,
        year: String? = null,
        genres: List<String> = emptyList(),
        voteAverage: Float = 0f
    ) {
        viewModelScope.launch {
            try {
                val isIn = repository.isInWatchlist(titleId).first()
                if (isIn) {
                    repository.removeFromWatchlist(titleId)
                } else {
                    repository.addToWatchlist(
                        DbWatchlist(
                            titleId = titleId,
                            titleType = type.name,
                            titleName = name,
                            titlePosterUrl = posterUrl,
                            titleYear = year?.takeIf { it.isNotBlank() && it != "N/A" },
                            titleGenres = genres.takeIf { it.isNotEmpty() }?.joinToString(","),
                            titleVoteAverage = voteAverage.takeIf { it > 0f },
                            collectionId = collectionId,
                            collectionName = collectionName,
                            collectionPosterUrl = collectionPosterUrl
                        )
                    )
                }
            } catch (e: Exception) {
                Log.e(tag, "Error toggling watchlist: ${e.localizedMessage}")
            }
        }
    }

    fun addAllToWatchlist(titles: List<CineTitle>) {
        viewModelScope.launch {
            try {
                repository.addAllToWatchlist(titles)
            } catch (e: Exception) {
                Log.e(tag, "Error adding titles to watchlist: ${e.localizedMessage}")
            }
        }
    }

    fun setSeasonStatus(titleId: String, seasonNumber: Int, status: SeasonStatus) {
        viewModelScope.launch {
            try {
                repository.setSeasonStatus(titleId, seasonNumber, status)
            } catch (e: Exception) {
                Log.e(tag, "Error updating season $seasonNumber status: ${e.localizedMessage}")
            }
        }
    }

    fun deleteLog(id: Int) {
        viewModelScope.launch {
            try {
                repository.deleteLogById(id)
            } catch (e: Exception) {
                Log.e(tag, "Error deleting log: ${e.localizedMessage}")
            }
        }
    }

    fun addTitleToCustomList(listId: Int, title: CineTitle) {
        viewModelScope.launch {
            try {
                val currentList = repository.getCustomListTitles(listId).first()
                val nextIndex = currentList.size
                repository.addTitleToCustomList(
                    listId = listId,
                    titleId = title.id,
                    titleType = title.type.name,
                    titleName = title.title,
                    titlePosterUrl = title.posterUrl,
                    orderIndex = nextIndex
                )
            } catch (e: Exception) {
                Log.e(tag, "Error adding title to custom list: ${e.localizedMessage}")
            }
        }
    }
}
