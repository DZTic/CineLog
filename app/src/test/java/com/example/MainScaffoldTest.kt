package com.example

import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.example.ui.CineViewModelFactory
import com.example.ui.theme.MyApplicationTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** #181 and #183: the bottom bar, the title bars and the system insets around the screens. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "fr-w411dp-h891dp")
class MainScaffoldTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private val backend = FakeBackend()
    private val navigationInset = 60

    @Before
    fun setup() {
        composeTestRule.setContent {
            MyApplicationTheme {
                MainAppScaffold(CineViewModelFactory(null, backend.repository, backend.preferenceManager))
            }
        }
        composeTestRule.runOnIdle {
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, navigationInset))
                .build()
            val content = composeTestRule.activity.findViewById<ViewGroup>(android.R.id.content)
            ViewCompat.dispatchApplyWindowInsets(content.getChildAt(0) as View, insets)
        }
        composeTestRule.waitForIdle()
    }

    @After
    fun tearDown() {
        // Also clears the ViewModels of the navigation entries.
        composeTestRule.runOnIdle { composeTestRule.activity.viewModelStore.clear() }
        composeTestRule.waitForIdle()
        backend.close()
    }

    private fun tab(label: String) = composeTestRule.onNode(
        SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab) and
            (hasText(label) or hasContentDescription(label))
    )

    private fun rootBottom() = composeTestRule.onRoot().fetchSemanticsNode().boundsInRoot.bottom

    @Test
    fun theBottomBar_isMadeOfTabs() {
        tab("Accueil").assertIsSelected()
        tab("Profil").assertIsNotSelected().performClick()
        composeTestRule.waitForIdle()
        tab("Profil").assertIsSelected()
        tab("Accueil").assertIsNotSelected()
    }

    @Test
    fun theProfile_hasOneTitleBar_withTheSettings() {
        tab("Profil").performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, composeTestRule.onAllNodesWithText("Profil & Statistiques").fetchSemanticsNodes().size)
        assertEquals(0, composeTestRule.onAllNodesWithText("Mon Profil CinéLog").fetchSemanticsNodes().size)

        composeTestRule.onNodeWithContentDescription("Paramètres").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("tmdb_api_key_field").assertExists()
    }

    @Test
    fun withoutTheBottomBar_theNavigationInsetIsAppliedOnce() {
        tab("Profil").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithContentDescription("Paramètres").performClick()
        composeTestRule.waitForIdle()

        // The whole page scrolls: its bottom edge is where the padding starts.
        val page = composeTestRule.onNode(hasScrollAction() and hasAnyDescendant(
            hasTestTag("tmdb_api_key_field")
        )).fetchSemanticsNode()
        assertEquals(rootBottom() - navigationInset, page.boundsInRoot.bottom, 1f)
    }
}
