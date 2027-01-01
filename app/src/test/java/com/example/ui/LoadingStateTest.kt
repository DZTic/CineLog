package com.example.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppDatabase
import com.example.data.CustomListDao
import com.example.data.DbCustomList
import com.example.data.DbCustomListTitle
import com.example.data.DbLogEntry
import com.example.data.DbWatchlist
import com.example.data.LogDao
import com.example.data.PreferenceManager
import com.example.data.Repository
import com.example.data.TmdbApiService
import com.example.data.WatchlistDao
import com.example.ui.home.HomeScreen
import com.example.ui.home.HomeViewModel
import com.example.ui.lists.ListsScreen
import com.example.ui.lists.ListsViewModel
import com.example.ui.profile.ProfileScreen
import com.example.ui.profile.ProfileViewModel
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.watchlist.WatchlistScreen
import com.example.ui.watchlist.WatchlistViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.IOException
import java.lang.reflect.Proxy
import java.util.concurrent.atomic.AtomicInteger

/** #180: "nothing here" was shown, and suggestions requested, before Room had answered. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "fr")
class LoadingStateTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var database: AppDatabase
    private lateinit var preferenceManager: PreferenceManager
    private lateinit var repository: Repository
    private val databaseReady = CompletableDeferred<Unit>()
    private val apiCalls = AtomicInteger()

    private fun <T> Flow<T>.onceReady(): Flow<T> = flow {
        databaseReady.await()
        emitAll(this@onceReady)
    }

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        preferenceManager = PreferenceManager(context)
        // DataStore is shared between tests.
        runBlocking {
            preferenceManager.updateTmdbApiKey("")
            preferenceManager.updateHasDismissedOnboarding(false)
        }
        val logDao = database.logDao()
        val watchlistDao = database.watchlistDao()
        val customListDao = database.customListDao()
        repository = Repository(
            logDao = object : LogDao by logDao {
                override fun getAllLogs(): Flow<List<DbLogEntry>> = logDao.getAllLogs().onceReady()
                override fun observeWatchedTitleIds(): Flow<List<String>> = logDao.observeWatchedTitleIds().onceReady()
            },
            watchlistDao = object : WatchlistDao by watchlistDao {
                override fun getAllWatchlist(): Flow<List<DbWatchlist>> = watchlistDao.getAllWatchlist().onceReady()
                override fun observeCount(): Flow<Int> = watchlistDao.observeCount().onceReady()
            },
            customListDao = object : CustomListDao by customListDao {
                override fun getAllCustomLists(): Flow<List<DbCustomList>> = customListDao.getAllCustomLists().onceReady()
                override fun observeCount(): Flow<Int> = customListDao.observeCount().onceReady()
                override fun getCustomListTitles(listId: Int): Flow<List<DbCustomListTitle>> =
                    customListDao.getCustomListTitles(listId).onceReady()
            },
            seasonProgressDao = database.seasonProgressDao(),
            collectionCacheDao = database.collectionCacheDao(),
            sagaSizeDao = database.sagaSizeDao(),
            titleMetaCacheDao = database.titleMetaCacheDao(),
            preferenceManager = preferenceManager,
            context = context,
            tmdbApiOverride = Proxy.newProxyInstance(
                javaClass.classLoader, arrayOf(TmdbApiService::class.java)
            ) { _, _, _ ->
                apiCalls.incrementAndGet()
                throw IOException("offline")
            } as TmdbApiService
        )
    }

    @After
    fun tearDown() {
        runBlocking { preferenceManager.updateTmdbApiKey("") }
        database.close()
    }

    private fun count(matcher: SemanticsMatcher) =
        composeTestRule.onAllNodes(matcher).fetchSemanticsNodes().size

    private fun assertLoadsThenShows(loadingTag: String, emptyText: String, content: @Composable () -> Unit) {
        composeTestRule.setContent { MyApplicationTheme { content() } }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(loadingTag).assertIsDisplayed()
        assertEquals(0, count(hasText(emptyText, substring = true)))
        assertEquals("no request before the database has answered", 0, apiCalls.get())

        databaseReady.complete(Unit)
        composeTestRule.waitUntil(5_000) { count(hasText(emptyText, substring = true)) > 0 }
        assertEquals(0, count(hasTestTag(loadingTag)))
    }

    @Test
    fun home() {
        val viewModel = HomeViewModel(repository, preferenceManager)
        assertLoadsThenShows("home_loading", "Votre journal est vide") {
            HomeScreen(viewModel, onTitleClick = {}, onSagaClick = {}, onNavigateToDiscover = {})
        }
        composeTestRule.waitUntil(5_000) {
            // waitUntil alone does not run what is posted to the main thread.
            composeTestRule.waitForIdle()
            apiCalls.get() > 0
        }
    }

    @Test
    fun watchlist() {
        val viewModel = WatchlistViewModel(repository, preferenceManager)
        assertLoadsThenShows("watchlist_loading", "Votre Watchlist est vide") {
            WatchlistScreen(viewModel, onTitleClick = {}, onSagaClick = {})
        }
    }

    @Test
    fun profile() {
        val viewModel = ProfileViewModel(repository)
        assertLoadsThenShows("profile_loading", "Aucun visionnage journalisé") { ProfileScreen(viewModel) }
    }

    @Test
    fun lists() {
        val viewModel = ListsViewModel(repository)
        assertLoadsThenShows("lists_loading", "Vous n'avez créé aucune liste") {
            ListsScreen(viewModel, onTitleClick = {})
        }
    }

    /** #176: the banner stayed until the process died. */
    @Test
    fun onboardingBanner_disappearsOnceATokenIsSaved() {
        databaseReady.complete(Unit)
        val viewModel = HomeViewModel(repository, preferenceManager)
        composeTestRule.setContent {
            MyApplicationTheme {
                HomeScreen(viewModel, onTitleClick = {}, onSagaClick = {}, onNavigateToDiscover = {})
            }
        }
        val banner = hasTestTag("onboarding_banner")
        composeTestRule.waitUntil(5_000) { count(banner) == 1 }

        // What the Settings screen does, with its own ViewModel.
        runBlocking { preferenceManager.updateTmdbApiKey("token") }

        composeTestRule.waitUntil(5_000) { count(banner) == 0 }
    }
}
