package com.example.ui.home

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import com.example.FakeBackend
import com.example.data.DbCollectionCache
import com.example.data.DbLogEntry
import com.example.data.DbWatchlist
import com.example.data.TitleType
import com.example.ui.components.GroupedDisplay
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.concurrent.LinkedBlockingQueue
import kotlin.coroutines.CoroutineContext

/** #174: the journal was filtered, sorted and grouped on the main thread at each keystroke. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "fr-w411dp-h891dp")
class HomeUiStateTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    /** Runs the computations, unless [paused]. */
    private class PausableDispatcher : CoroutineDispatcher() {
        @Volatile var paused = false
        private val waiting = LinkedBlockingQueue<Runnable>()

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            if (paused) waiting += block else Dispatchers.Default.dispatch(context, block)
        }

        fun resume() {
            paused = false
            while (true) Dispatchers.Default.dispatch(Dispatchers.Default, waiting.poll() ?: return)
        }
    }

    private val backend = FakeBackend()
    private val dispatcher = PausableDispatcher()
    private val viewModel by lazy {
        HomeViewModel(backend.repository, backend.preferenceManager, defaultDispatcher = dispatcher)
    }

    @After
    fun tearDown() = backend.close(viewModel)

    private fun log(
        titleId: String,
        name: String,
        day: Int,
        type: TitleType = TitleType.FILM,
        note: Float = 0f,
        critique: String = ""
    ) = DbLogEntry(
        titleId = titleId, titleType = type.name, titleName = name, titlePosterUrl = null,
        dateVue = day * 86_400_000L, note = note, critique = critique, revisionnage = false, spoiler = false
    )

    private fun fillJournal() = runBlocking {
        with(backend.database) {
            logDao().insertLogs(
                listOf(
                    log("movie_1", "Alien", day = 1, note = 4f),
                    log("movie_2", "Aliens", day = 5, note = 3f),
                    log("movie_2", "Aliens", day = 2),
                    log("movie_3", "Heat", day = 3, critique = "Un DUEL d'acteurs"),
                    log("anime_4", "Monster", day = 4, type = TitleType.ANIME)
                )
            )
            watchlistDao().insertWatchlist(DbWatchlist("movie_9", "FILM", "Dune", null))
            // Learnt after these viewings were recorded.
            collectionCacheDao().upsertAll(
                listOf(DbCollectionCache("movie_1", 7, "Saga Alien"), DbCollectionCache("movie_2", 7, "Saga Alien"))
            )
        }
    }

    private fun waitUntil(condition: () -> Boolean) = composeTestRule.waitUntil(5_000) {
        composeTestRule.waitForIdle()
        condition()
    }

    private fun showHome(keyboard: SoftwareKeyboardController? = null) = composeTestRule.setContent {
        CompositionLocalProvider(LocalSoftwareKeyboardController provides keyboard) {
            MyApplicationTheme {
                HomeScreen(viewModel, onTitleClick = {}, onSagaClick = {}, onNavigateToDiscover = {})
            }
        }
    }

    private fun HomeCategory.labels() = items.map {
        when (it) {
            is GroupedDisplay.Single -> it.item.titleName
            is GroupedDisplay.Grouped -> "${it.group.collectionName} x${it.group.items.size}"
        }
    }

    private fun search(query: String): Map<TitleType, List<String>> {
        composeTestRule.runOnIdle { viewModel.setSearchQuery(query) }
        waitUntil { viewModel.uiState.value.query == query.trim() && !viewModel.uiState.value.isLoading }
        return viewModel.uiState.value.categories.associate { it.type to it.labels() }
    }

    @Test
    fun theJournal_isGroupedAndFiltered() {
        fillJournal()
        showHome()
        waitUntil { viewModel.uiState.value.watchedCount == 4 }

        val state = viewModel.uiState.value
        assertEquals(3.5f, state.averageScore)
        assertEquals(1, state.watchlistCount)
        assertEquals(listOf(4, 1), state.categories.map { it.viewingCount })
        assertEquals(
            mapOf(TitleType.FILM to listOf("Saga Alien x3", "Heat"), TitleType.ANIME to listOf("Monster")),
            search("")
        )

        // Title, review and saga, whatever the case; the counters do not follow the search.
        assertEquals(mapOf(TitleType.ANIME to listOf("Monster")), search(" mONst "))
        assertEquals(mapOf(TitleType.FILM to listOf("Heat")), search("duel"))
        assertEquals(mapOf(TitleType.FILM to listOf("Saga Alien x3")), search("saga"))
        assertEquals(3, viewModel.uiState.value.matchCount)
        assertEquals(4, viewModel.uiState.value.watchedCount)
        assertTrue(search("introuvable").isEmpty())
        assertEquals(false, viewModel.uiState.value.isJournalEmpty)
    }

    @Test
    fun typing_doesNotWaitForTheResults() {
        fillJournal()
        showHome()
        waitUntil { viewModel.uiState.value.watchedCount == 4 }

        dispatcher.paused = true
        "heat".forEach { composeTestRule.onNodeWithTag("home_search_bar").performTextInput(it.toString()) }
        composeTestRule.onNodeWithTag("home_search_bar").assertTextContains("heat")
        assertEquals("", viewModel.uiState.value.query)

        dispatcher.resume()
        waitUntil {
            composeTestRule.onAllNodes(hasText("Résultats (1)")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun theSearchKey_hidesTheKeyboard() {
        fillJournal()
        var hidden = 0
        showHome(object : SoftwareKeyboardController {
            override fun show() = Unit
            override fun hide() {
                hidden++
            }
        })
        waitUntil { viewModel.uiState.value.watchedCount == 4 }

        composeTestRule.onNodeWithTag("home_search_bar").performTextInput("heat")
        composeTestRule.onNodeWithTag("home_search_bar").performImeAction()

        composeTestRule.runOnIdle { assertEquals(1, hidden) }
    }
}
