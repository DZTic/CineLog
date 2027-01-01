package com.example.ui.settings

import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.example.FakeBackend
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** #181: the token being typed was lost on a rotation. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "fr-w411dp-h891dp")
class TokenFieldTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val backend = FakeBackend()
    private val viewModel by lazy { SettingsViewModel(backend.preferenceManager, backend.repository) }

    @After
    fun tearDown() {
        // DataStore is shared between tests.
        runBlocking { backend.preferenceManager.updateTmdbApiKey("") }
        backend.close(viewModel)
    }

    @Test
    fun typedToken_survivesARotation_andFollowsTheSavedOne() {
        runBlocking { backend.preferenceManager.updateTmdbApiKey("") }
        val tester = StateRestorationTester(composeTestRule)
        tester.setContent { MyApplicationTheme { SettingsScreen(viewModel) } }
        val field = composeTestRule.onNodeWithTag("tmdb_api_key_field")
        field.performScrollTo().performTextInput("abc")

        tester.emulateSavedInstanceStateRestore()
        composeTestRule.onNodeWithContentDescription("Afficher le jeton").performScrollTo().performClick()
        field.assertTextContains("abc")

        composeTestRule.runOnIdle { viewModel.setTmdbApiKey("saved") }
        composeTestRule.waitForIdle()
        field.assertTextContains("saved")
    }
}
