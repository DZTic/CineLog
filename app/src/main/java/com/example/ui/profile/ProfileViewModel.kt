package com.example.ui.profile

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.*
import com.example.util.toUserMessageRes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ProfileViewModel(
    private val repository: Repository
) : ViewModel() {
    private val tag = "ProfileViewModel"

    init {
        viewModelScope.launch {
            // viewModelScope has no exception handler: anything uncaught here crashes the app (#179).
            try {
                repository.loadTitleMetaCacheFromDb()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(tag, "Error loading title metadata cache: ${e.localizedMessage}")
            }
            // Stats are built from title metadata: fetch what is missing (and refresh a few stale
            // entries) on every visit instead of waiting for a manual pull-to-refresh (#154).
            try {
                repository.enrichLogMetadata(repository.allLogs.first())
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(tag, "Error enriching log metadata: ${e.localizedMessage}")
            }
        }
    }
    // Everything below is null until Room has answered: an empty list means there is nothing (#180).
    val allLogs: StateFlow<List<DbLogEntry>?> = repository.allLogs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val allWatchlist: StateFlow<List<DbWatchlist>?> = repository.allWatchlist
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val allCustomLists: StateFlow<List<DbCustomList>?> = repository.allCustomLists
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val profileStats: StateFlow<ProfileStats?> = combine(
        allLogs.filterNotNull(),
        allWatchlist.filterNotNull(),
        repository.titleMetaCacheFlow
    ) { logs, watchlist, _ ->
        withContext(Dispatchers.Default) {
            repository.getProfileStats(logs, watchlist)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val _profileRefreshing = MutableStateFlow(false)
    val profileRefreshing: StateFlow<Boolean> = _profileRefreshing.asStateFlow()

    /** String resource describing the last failed refresh, until [clearProfileError] is called. */
    private val _profileError = MutableStateFlow<Int?>(null)
    val profileError: StateFlow<Int?> = _profileError.asStateFlow()

    fun clearProfileError() {
        _profileError.value = null
    }

    fun refreshProfile() {
        viewModelScope.launch {
            _profileRefreshing.value = true
            _profileError.value = null
            try {
                repository.enrichLogMetadata(allLogs.value ?: repository.allLogs.first())
                delay(600)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.e(tag, "Error refreshing profile: ${e.localizedMessage}")
                _profileError.value = e.toUserMessageRes()
            } finally {
                _profileRefreshing.value = false
            }
        }
    }
}
