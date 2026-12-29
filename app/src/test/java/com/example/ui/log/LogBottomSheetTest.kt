package com.example.ui.log

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppDatabase
import com.example.data.CineTitle
import com.example.data.DbLogEntry
import com.example.data.PreferenceManager
import com.example.data.Repository
import com.example.data.TitleType
import com.example.data.UNRATED
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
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

/** #168: 3 stars were saved without asking, and a rotation lost what had been typed. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "fr-w411dp-h891dp")
class LogBottomSheetTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var database: AppDatabase
    private lateinit var viewModel: LogViewModel

    private val title = CineTitle(
        id = "movie_1", type = TitleType.FILM, title = "Stalker", year = "1979", posterUrl = "/p.jpg",
        synopsis = "", genres = emptyList(), voteAverage = 4f,
        collectionId = 7, collectionName = "Saga", collectionPosterUrl = null
    )
    private val existing = DbLogEntry(
        id = 12, titleId = "movie_1", titleType = "FILM", titleName = "Stalker", titlePosterUrl = "/p.jpg",
        dateVue = 1_600_000_000_000L, note = 4.5f, critique = "Vu", revisionnage = true, spoiler = false,
        collectionId = 7, collectionName = "Saga"
    )

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        viewModel = LogViewModel(
            Repository(
                logDao = database.logDao(),
                watchlistDao = database.watchlistDao(),
                customListDao = database.customListDao(),
                seasonProgressDao = database.seasonProgressDao(),
                collectionCacheDao = database.collectionCacheDao(),
                sagaSizeDao = database.sagaSizeDao(),
                titleMetaCacheDao = database.titleMetaCacheDao(),
                preferenceManager = PreferenceManager(context),
                context = context,
                // Cancelled: no metadata request after a save.
                applicationScope = CoroutineScope(Job().apply { cancel() })
            )
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    /** Same state as MainAppScaffold. */
    private fun showSheet(log: DbLogEntry? = null): StateRestorationTester {
        val tester = StateRestorationTester(composeTestRule)
        tester.setContent {
            var loggingTitle by rememberSaveable(stateSaver = LogTitleSaver) { mutableStateOf<CineTitle?>(title) }
            var editingLog by rememberSaveable(stateSaver = LogEntrySaver) { mutableStateOf(log) }
            MyApplicationTheme {
                loggingTitle?.let {
                    LogBottomSheet(it, viewModel, existingLog = editingLog, onDismiss = {
                        loggingTitle = null
                        editingLog = null
                    })
                }
            }
        }
        return tester
    }

    private fun save(): DbLogEntry {
        composeTestRule.onNodeWithTag("btn_save_log").performScrollTo().performClick()
        composeTestRule.waitUntil(5_000) {
            runBlocking { database.logDao().getAllLogsList() }.isNotEmpty()
        }
        return runBlocking { database.logDao().getAllLogsList() }.single()
    }

    @Test
    fun savingWithoutTouchingTheStars_leavesTheViewingUnrated() {
        showSheet()
        composeTestRule.onNodeWithText("Sans note").assertIsDisplayed()

        assertEquals(UNRATED, save().note)
    }

    @Test
    fun aRatingCanBeCleared() {
        showSheet(existing)
        composeTestRule.onNodeWithText("4.5 ★").assertIsDisplayed()

        composeTestRule.onNodeWithTag("btn_clear_rating").performClick()
        composeTestRule.onNodeWithText("Sans note").assertIsDisplayed()

        assertEquals(existing.copy(note = UNRATED), save())
    }

    @Test
    fun aRotation_keepsTheSheetAndWhatWasTyped() {
        val tester = showSheet(existing)
        composeTestRule.onNodeWithTag("input_critique").performScrollTo().performTextInput("Superbe. ")
        composeTestRule.onNodeWithTag("toggle_spoilers").performScrollTo().performClick()

        tester.emulateSavedInstanceStateRestore()

        composeTestRule.onNodeWithTag("toggle_spoilers").performScrollTo().assertIsOn()
        val saved = save()
        assertEquals(true, saved.critique.contains("Superbe."))
        // The entry being edited is still the same one, not a new viewing.
        assertEquals(existing.copy(critique = saved.critique, spoiler = true), saved)
    }

    @Test
    fun theDatePicker_opensOnTheDayOfTheViewing() {
        showSheet(existing)
        composeTestRule.onNodeWithText("Modifier").performScrollTo().performClick()

        val ok = ApplicationProvider.getApplicationContext<Context>().getString(android.R.string.ok)
        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodesWithText(ok).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText(ok).performClick()

        assertEquals(existing.dateVue, save().dateVue)
    }
}
