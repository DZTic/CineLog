package com.example.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.SemanticsMatcher
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppDatabase
import com.example.data.DbCustomList
import com.example.data.DbCustomListTitle
import com.example.data.DbWatchlist
import com.example.data.PreferenceManager
import com.example.data.Repository
import com.example.ui.lists.ListsScreen
import com.example.ui.lists.ListsViewModel
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.watchlist.WatchlistScreen
import com.example.ui.watchlist.WatchlistViewModel
import kotlinx.coroutines.flow.first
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

/** #182: an accidental swipe deleted the entry for good, with its date and metadata. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "fr")
class UndoDeletionTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var database: AppDatabase
    private lateinit var preferenceManager: PreferenceManager
    private lateinit var repository: Repository

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        preferenceManager = PreferenceManager(context)
        repository = Repository(
            logDao = database.logDao(),
            watchlistDao = database.watchlistDao(),
            customListDao = database.customListDao(),
            seasonProgressDao = database.seasonProgressDao(),
            collectionCacheDao = database.collectionCacheDao(),
            sagaSizeDao = database.sagaSizeDao(),
            titleMetaCacheDao = database.titleMetaCacheDao(),
            preferenceManager = preferenceManager,
            context = context
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun setContent(content: @Composable () -> Unit) =
        composeTestRule.setContent { MyApplicationTheme { content() } }

    private fun waitFor(matcher: SemanticsMatcher) = composeTestRule.waitUntil(5_000) {
        composeTestRule.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
    }

    private fun waitUntilGone(matcher: SemanticsMatcher) = composeTestRule.waitUntil(5_000) {
        composeTestRule.onAllNodes(matcher).fetchSemanticsNodes().isEmpty()
    }

    @Test
    fun undoingAWatchlistSwipe_restoresTheSameEntryOnScreen() {
        val entry = DbWatchlist(
            titleId = "movie_1",
            titleType = "FILM",
            titleName = "Stalker",
            titlePosterUrl = null,
            dateAdded = 1_600_000_000_000L,
            titleYear = "1979",
            titleGenres = "Drame",
            titleVoteAverage = 4.1f
        )
        // A second entry keeps the grid on screen, with the state it saved for the deleted row.
        val other = entry.copy(titleId = "movie_2", titleName = "Solaris", dateAdded = 1_500_000_000_000L)
        runBlocking { database.watchlistDao().insertWatchlists(listOf(entry, other)) }
        val viewModel = WatchlistViewModel(repository, preferenceManager)
        composeTestRule.runOnUiThread { viewModel.setWatchlistViewMode(CollectionViewMode.LIST) }
        setContent { WatchlistScreen(viewModel, onTitleClick = {}, onSagaClick = {}) }
        val row = hasContentDescription("Stalker, Film", substring = true)
        waitFor(row)
        val initialLeft = composeTestRule.onNode(row).fetchSemanticsNode().positionInRoot.x

        composeTestRule.onNode(row).performTouchInput { swipeRight() }
        waitUntilGone(row)
        composeTestRule.onNodeWithText("« Stalker » retiré de la watchlist").assertIsDisplayed()
        composeTestRule.onNodeWithText("Annuler").performClick()

        waitFor(row)
        composeTestRule.waitForIdle()
        composeTestRule.onNode(row).assertIsDisplayed()
        assertEquals(initialLeft, composeTestRule.onNode(row).fetchSemanticsNode().positionInRoot.x, 0.5f)
        assertEquals(listOf(entry, other), runBlocking { database.watchlistDao().getAllWatchlistList() })
    }

    @Test
    fun undoingARemovalFromAList_restoresItsPosition() {
        val dao = database.customListDao()
        val listId = runBlocking {
            val id = dao.insertCustomList(DbCustomList(name = "Ma liste", description = "")).toInt()
            dao.insertCustomListTitles(
                listOf("A", "B", "C").mapIndexed { index, name ->
                    DbCustomListTitle(
                        listId = id,
                        titleId = "movie_$index",
                        titleType = "FILM",
                        titleName = "Film $name",
                        titlePosterUrl = null,
                        orderIndex = index
                    )
                }
            )
            id
        }
        val before = runBlocking { dao.getCustomListTitles(listId).first() }
        setContent { ListsScreen(ListsViewModel(repository), onTitleClick = {}) }
        waitFor(hasText("Ma liste"))
        composeTestRule.onNodeWithText("Ma liste").performClick()
        waitFor(hasText("Film B"))

        composeTestRule.onNodeWithContentDescription("Retirer Film B de la liste").performClick()
        waitUntilGone(hasText("Film B"))
        composeTestRule.onNodeWithText("« Film B » retiré de la liste").assertIsDisplayed()
        composeTestRule.onNodeWithText("Annuler").performClick()

        waitFor(hasText("Film B"))
        assertEquals(before, runBlocking { dao.getCustomListTitles(listId).first() })
    }
}
