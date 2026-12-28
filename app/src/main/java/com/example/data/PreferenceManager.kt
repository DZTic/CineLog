package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import java.io.IOException

val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "cinelog_preferences")

class PreferenceManager(context: Context) {

    private val dataStore: DataStore<Preferences> = context.dataStore

    companion object {
        val KEY_TMDB_API_KEY = stringPreferencesKey("tmdb_api_key")
        val KEY_HOME_VIEW_MODE = stringPreferencesKey("home_view_mode")
        val KEY_HOME_COLLAPSED_CATEGORIES = stringSetPreferencesKey("home_collapsed_categories")
        val KEY_WATCHLIST_VIEW_MODE = stringPreferencesKey("watchlist_view_mode")
        val KEY_WATCHLIST_COLLAPSED_CATEGORIES = stringSetPreferencesKey("watchlist_collapsed_categories")
        val KEY_WATCHLIST_SORT = stringPreferencesKey("watchlist_sort")
        val KEY_WATCHLIST_TYPE_FILTER = stringPreferencesKey("watchlist_type_filter")
        val KEY_WATCHLIST_GENRE_FILTER = stringPreferencesKey("watchlist_genre_filter")
        val KEY_WATCHLIST_YEAR_FILTER = stringPreferencesKey("watchlist_year_filter")
        val KEY_HAS_DISMISSED_ONBOARDING = booleanPreferencesKey("has_dismissed_onboarding")
        /** Version of the title_meta_cache content; bumped when its mapping changes (#141). */
        val KEY_TITLE_META_VERSION = intPreferencesKey("title_meta_version")
        /** Version of the saga_size_cache content; bumped when it must be computed again (#165). */
        val KEY_SAGA_SIZE_VERSION = intPreferencesKey("saga_size_version")
        val KEY_SEARCH_HISTORY = stringPreferencesKey("search_history")
        val KEY_PINNED_SEARCHES = stringPreferencesKey("pinned_searches")
        val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        val KEY_DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val KEY_HIDE_COMMUNITY_RATINGS = booleanPreferencesKey("hide_community_ratings")
        val KEY_APP_LANGUAGE = stringPreferencesKey("app_language")
    }

    private val preferencesFlow: Flow<Preferences> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Last preferences read from DataStore, null until the first read completes. Started as soon
     * as this (application-wide) instance is created, so the synchronous getters below never
     * block the main thread (#140).
     */
    private val snapshot: StateFlow<Preferences?> =
        preferencesFlow.stateIn(scope, SharingStarted.Eagerly, null)

    /** True once DataStore has been read at least once. */
    val isLoaded: Boolean get() = snapshot.value != null

    /** Suspends until DataStore has been read at least once. */
    suspend fun awaitLoaded() {
        snapshot.first { it != null }
    }

    private fun currentPreferences(): Preferences = snapshot.value ?: emptyPreferences()

    private fun readTmdbApiKey(prefs: Preferences): String = run {
        prefs[KEY_TMDB_API_KEY] ?: ""
    }

    val tmdbApiKeyFlow: Flow<String> = preferencesFlow.map { readTmdbApiKey(it) }.distinctUntilChanged()

    private fun readHasDismissedOnboarding(prefs: Preferences): Boolean = run {
        prefs[KEY_HAS_DISMISSED_ONBOARDING] ?: false
    }

    val hasDismissedOnboardingFlow: Flow<Boolean> = preferencesFlow.map { readHasDismissedOnboarding(it) }.distinctUntilChanged()

    private fun readThemeMode(prefs: Preferences): String = run {
        prefs[KEY_THEME_MODE] ?: "DARK"
    }

    val themeModeFlow: Flow<String> = preferencesFlow.map { readThemeMode(it) }.distinctUntilChanged()

    private fun readDynamicColor(prefs: Preferences): Boolean = run {
        prefs[KEY_DYNAMIC_COLOR] ?: false
    }

    private fun readHideCommunityRatings(prefs: Preferences): Boolean =
        prefs[KEY_HIDE_COMMUNITY_RATINGS] ?: false

    val hideCommunityRatingsFlow: Flow<Boolean> =
        preferencesFlow.map { readHideCommunityRatings(it) }.distinctUntilChanged()

    val dynamicColorFlow: Flow<Boolean> = preferencesFlow.map { readDynamicColor(it) }.distinctUntilChanged()

    private fun readAppLanguage(prefs: Preferences): String = run {
        prefs[KEY_APP_LANGUAGE] ?: "system"
    }

    val appLanguageFlow: Flow<String> = preferencesFlow.map { readAppLanguage(it) }.distinctUntilChanged()

    private fun readHomeViewMode(prefs: Preferences): String = run {
        prefs[KEY_HOME_VIEW_MODE] ?: "LIST"
    }

    val homeViewModeFlow: Flow<String> = preferencesFlow.map { readHomeViewMode(it) }.distinctUntilChanged()

    private fun readHomeCollapsedCategories(prefs: Preferences): Set<String> = run {
        prefs[KEY_HOME_COLLAPSED_CATEGORIES] ?: emptySet()
    }

    val homeCollapsedCategoriesFlow: Flow<Set<String>> = preferencesFlow.map { readHomeCollapsedCategories(it) }.distinctUntilChanged()

    private fun readWatchlistViewMode(prefs: Preferences): String = run {
        prefs[KEY_WATCHLIST_VIEW_MODE] ?: "GRID"
    }

    val watchlistViewModeFlow: Flow<String> = preferencesFlow.map { readWatchlistViewMode(it) }.distinctUntilChanged()

    private fun readWatchlistCollapsedCategories(prefs: Preferences): Set<String> = run {
        prefs[KEY_WATCHLIST_COLLAPSED_CATEGORIES] ?: emptySet()
    }

    val watchlistCollapsedCategoriesFlow: Flow<Set<String>> = preferencesFlow.map { readWatchlistCollapsedCategories(it) }.distinctUntilChanged()

    private fun readWatchlistSort(prefs: Preferences): String = run {
        prefs[KEY_WATCHLIST_SORT] ?: "DATE_ADDED"
    }

    val watchlistSortFlow: Flow<String> = preferencesFlow.map { readWatchlistSort(it) }.distinctUntilChanged()

    private fun readWatchlistTypeFilter(prefs: Preferences): String = run {
        prefs[KEY_WATCHLIST_TYPE_FILTER] ?: ""
    }

    val watchlistTypeFilterFlow: Flow<String> = preferencesFlow.map { readWatchlistTypeFilter(it) }.distinctUntilChanged()

    private fun readWatchlistGenreFilter(prefs: Preferences): String = run {
        prefs[KEY_WATCHLIST_GENRE_FILTER] ?: ""
    }

    val watchlistGenreFilterFlow: Flow<String> = preferencesFlow.map { readWatchlistGenreFilter(it) }.distinctUntilChanged()

    private fun readWatchlistYearFilter(prefs: Preferences): String = run {
        prefs[KEY_WATCHLIST_YEAR_FILTER] ?: ""
    }

    val watchlistYearFilterFlow: Flow<String> = preferencesFlow.map { readWatchlistYearFilter(it) }.distinctUntilChanged()

    private fun readSearchHistory(prefs: Preferences): List<String> = run {
        val raw = prefs[KEY_SEARCH_HISTORY] ?: ""
        if (raw.isBlank()) emptyList()
        else runCatching {
            val array = JSONArray(raw)
            List(array.length()) { array.getString(it) }
        }.getOrDefault(emptyList())
    }

    val searchHistoryFlow: Flow<List<String>> = preferencesFlow.map { readSearchHistory(it) }.distinctUntilChanged()

    private fun readPinnedSearches(prefs: Preferences): List<String> = run {
        val raw = prefs[KEY_PINNED_SEARCHES] ?: ""
        if (raw.isBlank()) emptyList()
        else runCatching {
            val array = JSONArray(raw)
            List(array.length()) { array.getString(it) }
        }.getOrDefault(emptyList())
    }

    val pinnedSearchesFlow: Flow<List<String>> = preferencesFlow.map { readPinnedSearches(it) }.distinctUntilChanged()

    // Suspend getters for non-blocking asynchronous reads
    suspend fun getTmdbApiKeyAsync(): String = tmdbApiKeyFlow.first()
    suspend fun hasDismissedOnboardingAsync(): Boolean = hasDismissedOnboardingFlow.first()
    suspend fun getThemeModeAsync(): String = themeModeFlow.first()
    suspend fun getTitleMetaVersion(): Int = preferencesFlow.map { it[KEY_TITLE_META_VERSION] ?: 0 }.first()
    suspend fun updateTitleMetaVersion(version: Int) {
        dataStore.edit { prefs -> prefs[KEY_TITLE_META_VERSION] = version }
    }
    suspend fun getSagaSizeVersion(): Int = preferencesFlow.map { it[KEY_SAGA_SIZE_VERSION] ?: 0 }.first()
    suspend fun updateSagaSizeVersion(version: Int) {
        dataStore.edit { prefs -> prefs[KEY_SAGA_SIZE_VERSION] = version }
    }
    suspend fun isDynamicColorEnabledAsync(): Boolean = dynamicColorFlow.first()
    suspend fun getAppLanguageAsync(): String = appLanguageFlow.first()
    suspend fun getHomeViewModeAsync(): String = homeViewModeFlow.first()
    suspend fun getHomeCollapsedCategoriesAsync(): Set<String> = homeCollapsedCategoriesFlow.first()
    suspend fun getWatchlistViewModeAsync(): String = watchlistViewModeFlow.first()
    suspend fun getWatchlistCollapsedCategoriesAsync(): Set<String> = watchlistCollapsedCategoriesFlow.first()
    suspend fun getWatchlistSortAsync(): String = watchlistSortFlow.first()
    suspend fun getWatchlistTypeFilterAsync(): String = watchlistTypeFilterFlow.first()
    suspend fun getWatchlistGenreFilterAsync(): String = watchlistGenreFilterFlow.first()
    suspend fun getWatchlistYearFilterAsync(): String = watchlistYearFilterFlow.first()
    suspend fun getSearchHistoryAsync(): List<String> = searchHistoryFlow.first()
    suspend fun getPinnedSearchesAsync(): List<String> = pinnedSearchesFlow.first()

    // Non-blocking current values (#140): read from the snapshot loaded in the background, or
    // the default while DataStore has not been read yet. ViewModels created before the first
    // read call awaitLoaded() and read again.
    fun getTmdbApiKey(): String = readTmdbApiKey(currentPreferences())

    fun hasDismissedOnboarding(): Boolean = readHasDismissedOnboarding(currentPreferences())

    fun getThemeMode(): String = readThemeMode(currentPreferences())

    fun isDynamicColorEnabled(): Boolean = readDynamicColor(currentPreferences())

    fun isHideCommunityRatings(): Boolean = readHideCommunityRatings(currentPreferences())

    fun getAppLanguage(): String = readAppLanguage(currentPreferences())

    fun getHomeViewMode(): String = readHomeViewMode(currentPreferences())

    fun getHomeCollapsedCategories(): Set<String> = readHomeCollapsedCategories(currentPreferences())

    fun getWatchlistViewMode(): String = readWatchlistViewMode(currentPreferences())

    fun getWatchlistCollapsedCategories(): Set<String> = readWatchlistCollapsedCategories(currentPreferences())

    fun getWatchlistSort(): String = readWatchlistSort(currentPreferences())

    fun getWatchlistTypeFilter(): String = readWatchlistTypeFilter(currentPreferences())

    fun getWatchlistGenreFilter(): String = readWatchlistGenreFilter(currentPreferences())

    fun getWatchlistYearFilter(): String = readWatchlistYearFilter(currentPreferences())

    fun getSearchHistory(): List<String> = readSearchHistory(currentPreferences())

    fun getPinnedSearches(): List<String> = readPinnedSearches(currentPreferences())

    // Suspend setters
    suspend fun updateTmdbApiKey(key: String) {
        dataStore.edit { prefs ->
            prefs[KEY_TMDB_API_KEY] = key.trim()
        }
    }

    suspend fun updateHasDismissedOnboarding(dismissed: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_HAS_DISMISSED_ONBOARDING] = dismissed
        }
    }

    suspend fun updateThemeMode(mode: String) {
        dataStore.edit { prefs ->
            prefs[KEY_THEME_MODE] = mode
        }
    }

    suspend fun updateDynamicColorEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_DYNAMIC_COLOR] = enabled
        }
    }

    suspend fun updateHideCommunityRatings(hidden: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_HIDE_COMMUNITY_RATINGS] = hidden
        }
    }

    suspend fun updateAppLanguage(languageCode: String) {
        dataStore.edit { prefs ->
            prefs[KEY_APP_LANGUAGE] = languageCode
        }
    }

    suspend fun updateHomeViewMode(mode: String) {
        dataStore.edit { prefs ->
            prefs[KEY_HOME_VIEW_MODE] = mode
        }
    }

    suspend fun updateHomeCollapsedCategories(categories: Set<String>) {
        dataStore.edit { prefs ->
            prefs[KEY_HOME_COLLAPSED_CATEGORIES] = categories
        }
    }

    suspend fun updateWatchlistViewMode(mode: String) {
        dataStore.edit { prefs ->
            prefs[KEY_WATCHLIST_VIEW_MODE] = mode
        }
    }

    suspend fun updateWatchlistCollapsedCategories(categories: Set<String>) {
        dataStore.edit { prefs ->
            prefs[KEY_WATCHLIST_COLLAPSED_CATEGORIES] = categories
        }
    }

    suspend fun updateWatchlistSort(sort: String) {
        dataStore.edit { prefs ->
            prefs[KEY_WATCHLIST_SORT] = sort
        }
    }

    suspend fun updateWatchlistTypeFilter(type: String) {
        dataStore.edit { prefs ->
            prefs[KEY_WATCHLIST_TYPE_FILTER] = type
        }
    }

    suspend fun updateWatchlistGenreFilter(genre: String) {
        dataStore.edit { prefs ->
            prefs[KEY_WATCHLIST_GENRE_FILTER] = genre
        }
    }

    suspend fun updateWatchlistYearFilter(year: String) {
        dataStore.edit { prefs ->
            prefs[KEY_WATCHLIST_YEAR_FILTER] = year
        }
    }

    suspend fun updateSearchHistory(history: List<String>) {
        val array = JSONArray()
        history.take(10).forEach { array.put(it) }
        dataStore.edit { prefs ->
            prefs[KEY_SEARCH_HISTORY] = array.toString()
        }
    }

    suspend fun updatePinnedSearches(pinned: List<String>) {
        val array = JSONArray()
        pinned.forEach { array.put(it) }
        dataStore.edit { prefs ->
            prefs[KEY_PINNED_SEARCHES] = array.toString()
        }
    }

    // Deprecated synchronous setters (using runBlocking)
    @Deprecated("Utiliser updateTmdbApiKey() dans une coroutine pour éviter de bloquer le Main Thread.", ReplaceWith("updateTmdbApiKey(key)"))
    fun setTmdbApiKey(key: String) = runBlocking {
        updateTmdbApiKey(key)
    }

    @Deprecated("Utiliser updateHasDismissedOnboarding() dans une coroutine pour éviter de bloquer le Main Thread.", ReplaceWith("updateHasDismissedOnboarding(dismissed)"))
    fun setHasDismissedOnboarding(dismissed: Boolean) = runBlocking {
        updateHasDismissedOnboarding(dismissed)
    }

    @Deprecated("Utiliser updateThemeMode() dans une coroutine pour éviter de bloquer le Main Thread.", ReplaceWith("updateThemeMode(mode)"))
    fun setThemeMode(mode: String) = runBlocking {
        updateThemeMode(mode)
    }

    @Deprecated("Utiliser updateDynamicColorEnabled() dans une coroutine pour éviter de bloquer le Main Thread.", ReplaceWith("updateDynamicColorEnabled(enabled)"))
    fun setDynamicColorEnabled(enabled: Boolean) = runBlocking {
        updateDynamicColorEnabled(enabled)
    }

    @Deprecated("Utiliser updateAppLanguage() dans une coroutine pour éviter de bloquer le Main Thread.", ReplaceWith("updateAppLanguage(languageCode)"))
    fun setAppLanguage(languageCode: String) = runBlocking {
        updateAppLanguage(languageCode)
    }

    @Deprecated("Utiliser updateHomeViewMode() dans une coroutine pour éviter de bloquer le Main Thread.", ReplaceWith("updateHomeViewMode(mode)"))
    fun setHomeViewMode(mode: String) = runBlocking {
        updateHomeViewMode(mode)
    }

    @Deprecated("Utiliser updateHomeCollapsedCategories() dans une coroutine pour éviter de bloquer le Main Thread.", ReplaceWith("updateHomeCollapsedCategories(categories)"))
    fun setHomeCollapsedCategories(categories: Set<String>) = runBlocking {
        updateHomeCollapsedCategories(categories)
    }

    @Deprecated("Utiliser updateWatchlistViewMode() dans une coroutine pour éviter de bloquer le Main Thread.", ReplaceWith("updateWatchlistViewMode(mode)"))
    fun setWatchlistViewMode(mode: String) = runBlocking {
        updateWatchlistViewMode(mode)
    }

    @Deprecated("Utiliser updateWatchlistCollapsedCategories() dans une coroutine pour éviter de bloquer le Main Thread.", ReplaceWith("updateWatchlistCollapsedCategories(categories)"))
    fun setWatchlistCollapsedCategories(categories: Set<String>) = runBlocking {
        updateWatchlistCollapsedCategories(categories)
    }

    @Deprecated("Utiliser updateWatchlistSort() dans une coroutine pour éviter de bloquer le Main Thread.", ReplaceWith("updateWatchlistSort(sort)"))
    fun setWatchlistSort(sort: String) = runBlocking {
        updateWatchlistSort(sort)
    }

    @Deprecated("Utiliser updateWatchlistTypeFilter() dans une coroutine pour éviter de bloquer le Main Thread.", ReplaceWith("updateWatchlistTypeFilter(type)"))
    fun setWatchlistTypeFilter(type: String) = runBlocking {
        updateWatchlistTypeFilter(type)
    }

    @Deprecated("Utiliser updateWatchlistGenreFilter() dans une coroutine pour éviter de bloquer le Main Thread.", ReplaceWith("updateWatchlistGenreFilter(genre)"))
    fun setWatchlistGenreFilter(genre: String) = runBlocking {
        updateWatchlistGenreFilter(genre)
    }

    @Deprecated("Utiliser updateWatchlistYearFilter() dans une coroutine pour éviter de bloquer le Main Thread.", ReplaceWith("updateWatchlistYearFilter(year)"))
    fun setWatchlistYearFilter(year: String) = runBlocking {
        updateWatchlistYearFilter(year)
    }

    @Deprecated("Utiliser updateSearchHistory() dans une coroutine pour éviter de bloquer le Main Thread.", ReplaceWith("updateSearchHistory(history)"))
    fun setSearchHistory(history: List<String>) = runBlocking {
        updateSearchHistory(history)
    }

    @Deprecated("Utiliser updatePinnedSearches() dans une coroutine pour éviter de bloquer le Main Thread.", ReplaceWith("updatePinnedSearches(pinned)"))
    fun setPinnedSearches(pinned: List<String>) = runBlocking {
        updatePinnedSearches(pinned)
    }
}
