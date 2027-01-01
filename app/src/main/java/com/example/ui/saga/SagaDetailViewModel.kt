package com.example.ui.saga

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.data.*
import com.example.util.toUserMessageRes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

class SagaDetailViewModel(
    private val repository: Repository
) : ViewModel() {
    private val tag = "SagaDetailViewModel"

    // True from the start: the first frame, drawn before the load, showed the error message.
    private val _sagaLoading = MutableStateFlow(true)
    val sagaLoading: StateFlow<Boolean> = _sagaLoading.asStateFlow()

    /** String resource describing the last loading failure. */
    private val _sagaError = MutableStateFlow<Int?>(null)
    val sagaError: StateFlow<Int?> = _sagaError.asStateFlow()

    private val _sagaInfo = MutableStateFlow<Repository.SagaInfo?>(null)
    val sagaInfo: StateFlow<Repository.SagaInfo?> = _sagaInfo.asStateFlow()

    private val _sagaTitles = MutableStateFlow<List<CineTitle>>(emptyList())
    val sagaTitles: StateFlow<List<CineTitle>> = _sagaTitles.asStateFlow()

    val watchedTitleIds: StateFlow<Set<String>> = repository.watchedTitleIds
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    val watchlistTitleIds: StateFlow<Set<String>> = repository.watchlistTitleIds
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    private var loadedCollectionId: Int? = null
    private var loadJob: Job? = null

    /** Called each time the screen is shown: only an error is loaded again (#167). */
    fun loadSagaDetail(collectionId: Int) {
        if (collectionId == loadedCollectionId && _sagaError.value == null) return
        loadedCollectionId = collectionId
        loadJob?.cancel()

        // Before launching: a second tap on "retry" must already see the load in progress.
        _sagaLoading.value = true
        _sagaError.value = null
        _sagaInfo.value = null
        _sagaTitles.value = emptyList()

        loadJob = viewModelScope.launch {
            try {
                val result = repository.getSagaDetail(collectionId)
                if (result != null) {
                    _sagaTitles.value = result.second
                    _sagaInfo.value = result.first
                } else {
                    _sagaError.value = R.string.saga_load_failed
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(tag, "Error loading saga detail: ${e.localizedMessage}")
                _sagaError.value = e.toUserMessageRes()
            }
            _sagaLoading.value = false
        }
    }

    fun addAllToWatchlist(titles: List<CineTitle>) {
        viewModelScope.launch {
            try {
                repository.addAllToWatchlist(titles)
            } catch (e: Exception) {
                Log.e(tag, "Error adding saga titles to watchlist: ${e.localizedMessage}")
            }
        }
    }
}
