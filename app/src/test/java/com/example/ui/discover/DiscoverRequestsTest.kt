package com.example.ui.discover

import android.content.Context
import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppDatabase
import com.example.data.JikanAnimeSearchResponse
import com.example.data.JikanApiService
import com.example.data.PreferenceManager
import com.example.data.Repository
import com.example.data.TitleType
import com.example.data.TmdbApiService
import com.example.data.TmdbMovieResult
import com.example.data.TmdbMovieSearchResponse
import com.example.data.TmdbTrendingMovieResponse
import com.example.data.TmdbTrendingTvResponse
import com.example.data.TmdbTvResult
import com.example.data.TmdbTvSearchResponse
import com.example.ui.theme.MyApplicationTheme
import com.example.util.FakeNetworkMonitor
import com.example.util.NetworkMonitor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.IOException
import java.lang.reflect.Proxy
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

/** #178: what Discover requests, and what it says while it does. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "fr-w411dp-h891dp")
class DiscoverRequestsTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var database: AppDatabase
    private lateinit var repository: Repository
    private val network = FakeNetworkMonitor()
    private val requests = CopyOnWriteArrayList<String>()
    @Volatile private var offline = false

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = Repository(
            logDao = database.logDao(),
            watchlistDao = database.watchlistDao(),
            customListDao = database.customListDao(),
            seasonProgressDao = database.seasonProgressDao(),
            collectionCacheDao = database.collectionCacheDao(),
            sagaSizeDao = database.sagaSizeDao(),
            titleMetaCacheDao = database.titleMetaCacheDao(),
            preferenceManager = PreferenceManager(context),
            context = context,
            tmdbApiOverride = fake(TmdbApiService::class.java) { name, args ->
                when (name) {
                    "searchMovie" -> TmdbMovieSearchResponse(if (args[0] == "star" && args[2] == 1) movies(1..3) else emptyList())
                    "searchTv" -> TmdbTvSearchResponse(emptyList())
                    "discoverMovies" -> TmdbTrendingMovieResponse(movies(100..129))
                    "discoverTv" -> TmdbTrendingTvResponse((200..229).map { TmdbTvResult(it, "Série $it", null, null, null, null) })
                    else -> error("unexpected call: $name")
                }
            },
            jikanApiOverride = fake(JikanApiService::class.java) { _, _ -> JikanAnimeSearchResponse(emptyList()) }
        )
    }

    private fun movies(ids: IntRange) = ids.map { TmdbMovieResult(it, "Film $it", null, "2020-01-01", null, null) }

    @Suppress("UNCHECKED_CAST")
    private fun <T> fake(type: Class<T>, answer: (String, Array<Any?>) -> Any): T =
        Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, args ->
            requests += method.name
            if (offline) throw IOException("offline")
            answer(method.name, args)
        } as T

    @After
    fun tearDown() {
        database.close()
    }

    private fun count(matcher: SemanticsMatcher) = composeTestRule.onAllNodes(matcher).fetchSemanticsNodes().size

    /** Robolectric's clock only moves when told to: without this, the debounce never ends. */
    private fun waitUntil(condition: () -> Boolean) = composeTestRule.waitUntil(5_000) {
        letTimePass(50)
        condition()
    }

    private fun letTimePass(millis: Long) {
        composeTestRule.waitForIdle()
        shadowOf(Looper.getMainLooper()).idleFor(millis, TimeUnit.MILLISECONDS)
        composeTestRule.waitForIdle()
    }

    private fun waitFor(matcher: SemanticsMatcher) = waitUntil { count(matcher) > 0 }

    private fun requestCount(name: String) = requests.count { it == name }

    /** Shows the screen and waits for the carousels. */
    private fun show(viewModel: DiscoverViewModel) {
        composeTestRule.setContent { MyApplicationTheme { DiscoverScreen(viewModel, onTitleClick = {}) } }
        waitUntil { !viewModel.discoverLoading.value && !viewModel.animeLoading.value }
        composeTestRule.waitForIdle()
    }

    @Test
    fun nothingFound_isOnlySaidOnceTheSearchIsDone() {
        val viewModel = DiscoverViewModel(repository, network)
        show(viewModel)
        val nothingFound = hasText("Aucun titre trouvé", substring = true)

        composeTestRule.onNodeWithTag("search_input_field").performTextInput("av")
        composeTestRule.waitForIdle()
        assertEquals("still typing", 0, count(nothingFound))
        assertEquals(0, requestCount("searchMovie"))

        waitFor(nothingFound)
        assertEquals(1, requestCount("searchMovie"))

        // Nor about the next text because of the previous answer.
        composeTestRule.onNodeWithTag("search_input_field").performTextInput("x")
        composeTestRule.waitForIdle()
        assertEquals("typing again", 0, count(nothingFound))
        waitFor(nothingFound)
    }

    @Test
    fun aTrailingSpace_doesNotSearchAgain() {
        val viewModel = DiscoverViewModel(repository, network)
        show(viewModel)
        composeTestRule.onNodeWithTag("search_input_field").performTextInput("star")
        waitFor(hasContentDescription("Film 1", substring = true))
        composeTestRule.waitForIdle()
        val before = requestCount("searchMovie")

        composeTestRule.runOnUiThread { viewModel.setSearchQuery("star ") }
        letTimePass(700)

        assertEquals(before, requestCount("searchMovie"))
        assertEquals(1, count(hasContentDescription("Film 1,", substring = true)))
    }

    @Test
    fun pullingACategory_reloadsThatCategory() {
        val viewModel = DiscoverViewModel(repository, network)
        show(viewModel)
        composeTestRule.runOnUiThread { viewModel.setFilter(TitleType.FILM) }
        waitFor(hasContentDescription("Film 100", substring = true))
        composeTestRule.waitForIdle()
        requests.clear()

        composeTestRule.onNode(hasScrollToIndexAction() and !hasSetTextAction()).performTouchInput { swipeDown() }
        waitUntil { requestCount("discoverMovies") > 0 }
        composeTestRule.waitForIdle()

        assertEquals("the hidden carousels are left alone", 0, requestCount("discoverTv"))
    }

    @Test
    fun reconnecting_onlyReloadsWhatIsMissing() {
        val viewModel = DiscoverViewModel(repository, network)
        show(viewModel)
        requests.clear()

        network.setOnline(false)
        composeTestRule.waitForIdle()
        network.setOnline(true)
        letTimePass(300)
        Thread.sleep(300)
        letTimePass(300)

        assertEquals("films and series are already there", 0, requestCount("discoverMovies"))
    }

    @Test
    fun reconnecting_replacesTheTitlesBundledInTheApp() {
        offline = true
        network.setOnline(false)
        val viewModel = DiscoverViewModel(repository, network)
        show(viewModel)
        // Offline, the carousel is not empty: it shows static titles.
        assertEquals(true, viewModel.trendingFilms.value.isNotEmpty())

        offline = false
        network.setOnline(true)

        waitUntil { viewModel.trendingFilms.value.any { it.id == "movie_100" } }
    }

    /** #181: with a large font the last chips were outside the screen. */
    @Test
    fun everyCategory_isReachableWithALargeFont() {
        val viewModel = DiscoverViewModel(repository, network)
        composeTestRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 2f)) {
                MyApplicationTheme { Box(Modifier.width(320.dp)) { DiscoverScreen(viewModel, onTitleClick = {}) } }
            }
        }

        composeTestRule.onNodeWithText("Animes").performScrollTo().performClick()

        composeTestRule.waitForIdle()
        assertEquals(TitleType.ANIME, viewModel.selectedFilter.value)
    }

    /** The first load starts in the constructor, and may even end there on a busy device. */
    @Test
    fun aLoadFasterThanTheConstructor_isNotAnError() {
        val slowMonitor = object : NetworkMonitor {
            override val isOnline: Flow<Boolean>
                get() {
                    // Read by the constructor once the load is started.
                    val end = System.currentTimeMillis() + 5_000
                    while (requestCount("discoverMovies") < 3 && System.currentTimeMillis() < end) Thread.sleep(10)
                    Thread.sleep(300)
                    return flowOf(true)
                }
        }
        // Resumes on the thread of the load instead of waiting for the main one.
        Dispatchers.setMain(Dispatchers.Unconfined)
        try {
            val viewModel = DiscoverViewModel(repository, slowMonitor)
            waitUntil { !viewModel.discoverLoading.value }

            assertEquals(null, viewModel.discoverError.value)
            assertEquals(20, viewModel.trendingFilms.value.size)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun theSearch_survivesTheDeathOfTheProcess() {
        val savedState = SavedStateHandle()
        DiscoverViewModel(repository, network, savedState).apply {
            setSearchQuery("star")
            setFilter(TitleType.FILM)
        }

        val restored = DiscoverViewModel(repository, network, SavedStateHandle(savedState.keys().associateWith { savedState.get<Any?>(it) }))

        assertEquals("star", restored.searchQuery.value)
        assertEquals(TitleType.FILM, restored.selectedFilter.value)
    }
}
