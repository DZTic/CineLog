package com.example.ui.detail

import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.FakeBackend
import com.example.data.TmdbCollectionDetail
import com.example.data.TmdbCollectionRef
import com.example.data.TmdbMovieDetail
import com.example.data.TmdbMovieResult
import com.example.data.TmdbSeason
import com.example.data.TmdbTvDetail
import com.example.ui.saga.SagaDetailScreen
import com.example.ui.saga.SagaDetailViewModel
import com.example.ui.theme.MyApplicationTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** #167: a title and a saga were loaded again on every return and every rotation. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "fr-w411dp-h891dp")
class DetailReloadTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Volatile private var offline = false
    @Volatile private var pendingResponse: CountDownLatch? = null
    @Volatile private var collectionOffline = false

    private val backend = FakeBackend { name, _ ->
        pendingResponse?.await(5, TimeUnit.SECONDS)
        if (offline || (collectionOffline && name == "getCollection")) throw IOException("offline")
        when (name) {
            "getMovieDetail" -> TmdbMovieDetail(
                1, "Alien", "Dans l'espace", "1979-05-25", null, null, null, 117, null,
                belongsToCollection = TmdbCollectionRef(7, "Alien - Saga", null)
            )
            "getCollection" -> TmdbCollectionDetail(7, "Alien - Saga", null, null, (1..4).map {
                TmdbMovieResult(it, "Film $it", null, "198$it-01-01", null, null)
            })
            "getTvDetail" -> TmdbTvDetail(
                2, "Longue série", null, "1990-01-01", null, null, null,
                seasons = (1..30).map { TmdbSeason(it, "Saison n°$it", it, 10, null) },
                credits = null
            )
            else -> error("unexpected call: $name")
        }
    }

    private val detail by lazy { DetailViewModel(backend.repository) }
    private val saga by lazy { SagaDetailViewModel(backend.repository) }

    @After
    fun tearDown() = backend.close(detail, saga)

    private fun waitUntil(condition: () -> Boolean) = composeTestRule.waitUntil(5_000) {
        composeTestRule.waitForIdle()
        condition()
    }

    private fun isShown(text: String) =
        composeTestRule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun comingBackToATitle_keepsItAndTheScrollPosition() {
        lateinit var navController: NavHostController
        composeTestRule.setContent {
            navController = rememberNavController()
            MyApplicationTheme {
                NavHost(navController, startDestination = "detail") {
                    composable("detail") { DetailScreen("tv_2", detail, onBackClick = {}, onLogClick = {}) }
                    composable("other") { }
                }
            }
        }
        waitUntil { isShown("Longue série") }
        composeTestRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Saison n°20"))

        composeTestRule.runOnIdle { navController.navigate("other") }
        composeTestRule.waitForIdle()
        composeTestRule.runOnIdle { navController.popBackStack() }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Saison n°20").assertIsDisplayed()
        assertEquals(1, backend.count("getTvDetail"))
    }

    @Test
    fun onlyVisibleSeasons_areComposed_andTheirStatusCanBeSet() {
        composeTestRule.setContent { MyApplicationTheme { DetailScreen("tv_2", detail, {}, {}) } }
        waitUntil { isShown("Saison n°1") }
        assertEquals(false, isShown("Saison n°30"))

        composeTestRule.onAllNodesWithText("Vue")[0].performClick()

        waitUntil { detail.currentSeasonProgress.value.isNotEmpty() }
        composeTestRule.onAllNodesWithText("Vue")[0].assertIsSelected()
    }

    @Test
    fun retryingTwice_loadsOnce() {
        offline = true
        detail.loadTitleDetail("movie_1")
        waitUntil { detail.detailError.value != null }
        assertEquals(false, detail.detailLoading.value)

        offline = false
        val response = CountDownLatch(1)
        pendingResponse = response
        detail.loadTitleDetail("movie_1")
        waitUntil { backend.count("getMovieDetail") == 2 }
        // Second tap while the request is running.
        detail.loadTitleDetail("movie_1")
        response.countDown()
        waitUntil { detail.currentTitle.value != null && detail.collectionTitles.value.isNotEmpty() }

        assertEquals("the failure, then one retry", 2, backend.count("getMovieDetail"))
        assertEquals(1, backend.count("getCollection"))
    }

    @Test
    fun aMissingSaga_isLoadedOnTheNextVisit() {
        collectionOffline = true
        detail.loadTitleDetail("movie_1")
        waitUntil { backend.count("getCollection") == 1 && detail.currentTitle.value != null }
        // Lets the failed request end.
        Thread.sleep(100)
        shadowOf(Looper.getMainLooper()).idle()

        collectionOffline = false
        detail.loadTitleDetail("movie_1")
        waitUntil { detail.collectionTitles.value.isNotEmpty() }

        assertEquals("the title itself is kept", 1, backend.count("getMovieDetail"))
    }

    @Test
    fun aSaga_isLoadedOnce_exceptAfterAnError() {
        offline = true
        composeTestRule.setContent { MyApplicationTheme { SagaDetailScreen(7, saga, {}, {}) } }
        waitUntil { isShown("Réessayer") }
        composeTestRule.onNodeWithText("Impossible de charger cette saga.").assertIsDisplayed()

        offline = false
        composeTestRule.onNodeWithText("Réessayer").performClick()
        waitUntil { isShown("Films de la saga") }
        assertEquals(2, backend.count("getCollection"))

        composeTestRule.runOnIdle { saga.loadSagaDetail(7) }
        composeTestRule.waitForIdle()
        assertNotNull(saga.sagaInfo.value)
        assertEquals(2, backend.count("getCollection"))
    }
}
