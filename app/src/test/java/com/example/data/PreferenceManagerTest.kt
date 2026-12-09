package com.example.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PreferenceManagerTest {

    private lateinit var preferenceManager: PreferenceManager

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        preferenceManager = PreferenceManager(context)
    }

    @Test
    fun testTmdbApiKey() = runTest {
        preferenceManager.updateTmdbApiKey("my_test_tmdb_key")
        assertEquals("my_test_tmdb_key", preferenceManager.tmdbApiKeyFlow.first())
        assertEquals("my_test_tmdb_key", preferenceManager.getTmdbApiKeyAsync())
        // Reset pour ne pas polluer les autres tests qui appellent l'API TMDB
        preferenceManager.updateTmdbApiKey("")
    }

    @Test
    fun testOnboardingDismissal() = runTest {
        preferenceManager.updateHasDismissedOnboarding(true)
        assertTrue(preferenceManager.hasDismissedOnboardingFlow.first())
        assertTrue(preferenceManager.hasDismissedOnboardingAsync())

        preferenceManager.updateHasDismissedOnboarding(false)
        assertFalse(preferenceManager.hasDismissedOnboardingFlow.first())
        assertFalse(preferenceManager.hasDismissedOnboardingAsync())
    }

    @Test
    fun testThemeAndDynamicColors() = runTest {
        preferenceManager.updateThemeMode("LIGHT")
        assertEquals("LIGHT", preferenceManager.themeModeFlow.first())
        assertEquals("LIGHT", preferenceManager.getThemeModeAsync())

        preferenceManager.updateDynamicColorEnabled(true)
        assertTrue(preferenceManager.dynamicColorFlow.first())
        assertTrue(preferenceManager.isDynamicColorEnabledAsync())
    }

    @Test
    fun testLanguage() = runTest {
        preferenceManager.updateAppLanguage("en")
        assertEquals("en", preferenceManager.appLanguageFlow.first())
        assertEquals("en", preferenceManager.getAppLanguageAsync())
    }

    @Test
    fun testHomeViewModeAndCollapsedCategories() = runTest {
        preferenceManager.updateHomeViewMode("GRID")
        assertEquals("GRID", preferenceManager.homeViewModeFlow.first())

        preferenceManager.updateHomeCollapsedCategories(setOf("FILM", "ANIME"))
        val categories = preferenceManager.homeCollapsedCategoriesFlow.first()
        assertEquals(2, categories.size)
        assertTrue(categories.contains("FILM"))
        assertTrue(categories.contains("ANIME"))
    }

    @Test
    fun testWatchlistPreferences() = runTest {
        preferenceManager.updateWatchlistViewMode("LIST")
        assertEquals("LIST", preferenceManager.watchlistViewModeFlow.first())

        preferenceManager.updateWatchlistSort("TITLE_AZ")
        assertEquals("TITLE_AZ", preferenceManager.watchlistSortFlow.first())

        preferenceManager.updateWatchlistTypeFilter("FILM")
        assertEquals("FILM", preferenceManager.watchlistTypeFilterFlow.first())

        preferenceManager.updateWatchlistGenreFilter("Action")
        assertEquals("Action", preferenceManager.watchlistGenreFilterFlow.first())

        preferenceManager.updateWatchlistYearFilter("2024")
        assertEquals("2024", preferenceManager.watchlistYearFilterFlow.first())
    }

    @Test
    fun testSearchHistoryAndPinnedSearches() = runTest {
        val history = listOf("Inception", "Interstellar", "Tenet")
        preferenceManager.updateSearchHistory(history)
        assertEquals(history, preferenceManager.searchHistoryFlow.first())

        val pinned = listOf("Oppenheimer", "Dune")
        preferenceManager.updatePinnedSearches(pinned)
        assertEquals(pinned, preferenceManager.pinnedSearchesFlow.first())
    }

    // --- #140: the synchronous getters read an in-memory snapshot and never block ---

    @Test
    fun syncGetters_readTheLoadedSnapshotAndFollowLaterWrites() = runBlocking {
        preferenceManager.updateWatchlistSort("TITLE_AZ")
        preferenceManager.awaitLoaded()
        assertTrue(preferenceManager.isLoaded)

        awaitValue("TITLE_AZ") { preferenceManager.getWatchlistSort() }
        preferenceManager.updateWatchlistSort("RATING")
        awaitValue("RATING") { preferenceManager.getWatchlistSort() }
        preferenceManager.updateWatchlistSort("DATE_ADDED")
    }

    @Test
    fun syncGetters_returnDefaultsInsteadOfBlockingBeforeTheFirstRead() {
        // A fresh instance may not have read DataStore yet: the getter must answer at once
        // (with the stored value or the default), never wait for the disk on the caller's thread.
        val fresh = PreferenceManager(ApplicationProvider.getApplicationContext())
        val start = System.nanoTime()
        fresh.getWatchlistViewMode()
        fresh.getSearchHistory()
        val elapsedMs = (System.nanoTime() - start) / 1_000_000
        assertTrue("getters took ${elapsedMs}ms", elapsedMs < 200)
    }

    private suspend fun <T> awaitValue(expected: T, read: () -> T) {
        repeat(100) {
            if (read() == expected) return
            delay(20)
        }
        assertEquals(expected, read())
    }
}
