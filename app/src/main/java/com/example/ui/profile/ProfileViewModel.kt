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
    // Null until Room has answered: zero means there is nothing (#180).
    val customListCount: StateFlow<Int?> = repository.customListCount
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /** Everything the screen shows about the viewings, computed off the main thread (#185). */
    val profileStats: StateFlow<ProfileStats?> = combine(
        repository.allLogs,
        repository.titleMetaCacheFlow
    ) { logs, _ -> repository.getProfileStats(logs) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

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
                repository.enrichLogMetadata(repository.allLogs.first())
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
