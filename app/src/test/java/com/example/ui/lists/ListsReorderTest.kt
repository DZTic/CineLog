package com.example.ui.lists

import android.content.Context
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppDatabase
import com.example.data.DbCustomList
import com.example.data.DbCustomListTitle
import com.example.data.PreferenceManager
import com.example.data.Repository
import com.example.ui.theme.MyApplicationTheme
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

/**
 * #149: dragging a title used to stop after one step (the item key contained its index, so the
 * item was recreated and the gesture cancelled) and the new order was never saved.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class ListsReorderTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var database: AppDatabase
    private lateinit var repository: Repository
    private var listId = 0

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
            context = context
        )
        runBlocking {
            val dao = database.customListDao()
            listId = dao.insertCustomList(DbCustomList(name = "Ma liste", description = "")).toInt()
            dao.insertCustomListTitles(
                listOf("A", "B", "C").mapIndexed { index, name ->
                    DbCustomListTitle(
                        listId = listId,
                        titleId = "movie_${index + 1}",
                        titleType = "FILM",
                        titleName = "Film $name",
                        titlePosterUrl = null,
                        orderIndex = index
                    )
                }
            )
        }
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun savedOrder(): List<String> = runBlocking {
        database.customListDao().getCustomListTitles(listId).first().map { it.titleName }
    }

    @Test
    fun draggingTheFirstTitleBelowTheOthers_movesItAllTheWayAndSavesTheOrder() {
        composeTestRule.setContent {
            MyApplicationTheme {
                ListsScreen(viewModel = ListsViewModel(repository), onTitleClick = {})
            }
        }
        // Lists come from a Room flow: wait for the first emission before clicking.
        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodes(androidx.compose.ui.test.hasText("Ma liste")).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText("Ma liste").performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodesWithTagExists("drag_handle_")
        }

        val firstId = runBlocking { database.customListDao().getCustomListTitles(listId).first().first().id }
        val rowSpacing = composeTestRule.onNodeWithText("Film B").fetchSemanticsNode().boundsInRoot.top -
            composeTestRule.onNodeWithText("Film A").fetchSemanticsNode().boundsInRoot.top
        composeTestRule.onNodeWithTag("drag_handle_$firstId").performTouchInput {
            down(center)
            // Many small moves across two rows: the old code lost the gesture right after the
            // first swap, so the title stopped one row down and the order was never saved.
            val distance = rowSpacing * 2.3f
            repeat(40) { moveBy(Offset(0f, distance / 40f)) }
            up()
        }

        composeTestRule.waitUntil(5_000) { savedOrder() == listOf("Film B", "Film C", "Film A") }
        assertEquals(listOf("Film B", "Film C", "Film A"), savedOrder())
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithTagExists(prefix: String): Boolean =
        onAllNodes(androidx.compose.ui.test.SemanticsMatcher("tag starts with $prefix") { node ->
            node.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.TestTag) { null }?.startsWith(prefix) == true
        }).fetchSemanticsNodes().isNotEmpty()
}
