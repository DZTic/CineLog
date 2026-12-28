package com.example.ui.lists

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppDatabase
import com.example.data.DbCustomList
import com.example.data.PreferenceManager
import com.example.data.Repository
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** #177: cancelled swipe, system back from a list's detail, dialogs surviving a recreation. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class ListsScreenStateTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var database: AppDatabase
    private lateinit var viewModel: ListsViewModel
    private var listId = 0

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        listId = runBlocking {
            database.customListDao().insertCustomList(DbCustomList(name = "Ma liste", description = "")).toInt()
        }
        viewModel = ListsViewModel(
            Repository(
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
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun setScreen(): StateRestorationTester {
        val restorationTester = StateRestorationTester(composeTestRule)
        restorationTester.setContent {
            MyApplicationTheme {
                ListsScreen(viewModel = viewModel, onTitleClick = {})
            }
        }
        waitForText("Ma liste")
        return restorationTester
    }

    private fun waitForText(text: String) = composeTestRule.waitUntil(5_000) {
        composeTestRule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }

    private fun card() = composeTestRule.onNodeWithTag("custom_list_item_$listId", useUnmergedTree = true)

    private fun savedLists(): Int = runBlocking { database.customListDao().getAllCustomListsList().size }

    @Test
    fun cancellingASwipeToDelete_bringsTheCardBack() {
        setScreen()
        val initialLeft = card().fetchSemanticsNode().positionInRoot.x

        card().performTouchInput { swipeRight() }
        composeTestRule.onNodeWithText("Supprimer la liste ?").assertIsDisplayed()
        composeTestRule.onNodeWithText("Annuler").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Supprimer la liste ?").assertDoesNotExist()
        card().assertIsDisplayed()
        assertEquals(initialLeft, card().fetchSemanticsNode().positionInRoot.x, 0.5f)
        assertEquals(1, savedLists())
    }

    @Test
    fun confirmingASwipeToDelete_deletesTheList() {
        setScreen()

        card().performTouchInput { swipeRight() }
        composeTestRule.onNodeWithText("Supprimer").performClick()

        composeTestRule.waitUntil(5_000) { savedLists() == 0 }
    }

    @Test
    fun systemBackFromAListDetail_returnsToTheOverview() {
        setScreen()
        composeTestRule.onNodeWithText("Ma liste").performClick()
        composeTestRule.onNodeWithTag("fab_create_list").assertDoesNotExist()

        composeTestRule.runOnUiThread { composeTestRule.activity.onBackPressedDispatcher.onBackPressed() }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("fab_create_list").assertIsDisplayed()
        assertFalse("back must not leave the screen", composeTestRule.activity.isFinishing)
    }

    @Test
    fun createDialogAndItsText_surviveARecreation() {
        val restorationTester = setScreen()
        composeTestRule.onNodeWithTag("fab_create_list").performClick()
        composeTestRule.onNodeWithTag("input_new_list_name").performTextInput("Polars")
        composeTestRule.onNodeWithTag("input_new_list_description").performTextInput("Années 70")

        restorationTester.emulateSavedInstanceStateRestore()

        composeTestRule.onNodeWithTag("input_new_list_name").assertTextContains("Polars")
        composeTestRule.onNodeWithTag("input_new_list_description").assertTextContains("Années 70")
    }

    @Test
    fun reopeningTheCreateDialog_startsEmpty() {
        setScreen()
        composeTestRule.onNodeWithTag("fab_create_list").performClick()
        composeTestRule.onNodeWithTag("input_new_list_name").performTextInput("Polars")
        composeTestRule.onNodeWithText("Annuler").performClick()

        composeTestRule.onNodeWithTag("fab_create_list").performClick()

        composeTestRule.onAllNodes(hasText("Polars")).fetchSemanticsNodes().let { assertEquals(0, it.size) }
    }

    @Test
    fun deleteConfirmation_survivesARecreation() {
        val restorationTester = setScreen()
        card().performTouchInput { swipeRight() }
        composeTestRule.onNodeWithText("Supprimer la liste ?").assertIsDisplayed()

        restorationTester.emulateSavedInstanceStateRestore()

        waitForText("Supprimer la liste ?")
        composeTestRule.onNodeWithText("Supprimer").performClick()
        composeTestRule.waitUntil(5_000) { savedLists() == 0 }
    }
}
