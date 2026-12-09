package com.example.ui.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ProfileViewModel(
    private val repository: Repository
) : ViewModel() {
    init {
        viewModelScope.launch {
            repository.loadTitleMetaCacheFromDb()
            // Stats are built from title metadata: fetch what is missing (and refresh a few stale
            // entries) on every visit instead of waiting for a manual pull-to-refresh (#154).
            try {
                repository.enrichLogMetadata(repository.allLogs.first())
            } catch (e: Exception) {
                if (e is CancellationException) throw e
            }
        }
    }
    val allLogs: StateFlow<List<DbLogEntry>> = repository.allLogs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allWatchlist: StateFlow<List<DbWatchlist>> = repository.allWatchlist
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allCustomLists: StateFlow<List<DbCustomList>> = repository.allCustomLists
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val profileStats: StateFlow<ProfileStats> = combine(allLogs, allWatchlist, repository.titleMetaCacheFlow) { logs, watchlist, _ ->
        withContext(Dispatchers.Default) {
            repository.getProfileStats(logs, watchlist)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ProfileStats())

    private val _profileRefreshing = MutableStateFlow(false)
    val profileRefreshing: StateFlow<Boolean> = _profileRefreshing.asStateFlow()

    fun refreshProfile() {
        viewModelScope.launch {
            _profileRefreshing.value = true
            try {
                repository.enrichLogMetadata(allLogs.value)
                delay(600)
            } finally {
                _profileRefreshing.value = false
            }
        }
    }
}
