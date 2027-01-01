package com.example.ui.components

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertRangeInfoEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import com.example.data.UNRATED
import com.example.ui.CollectionViewMode
import com.example.ui.theme.MyApplicationTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** #181: a screen reader said "star 1 … star 5" whatever the rating, and could not set one. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "fr")
class RatingAccessibilityTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private var rating by mutableFloatStateOf(UNRATED)
    private val bar get() = composeTestRule.onNodeWithTag("bar")

    private fun showInput() = composeTestRule.setContent {
        MyApplicationTheme {
            HalfStarRatingBar(rating, onRatingChanged = { rating = it }, modifier = Modifier.testTag("bar"), starSize = 36.dp)
        }
    }

    private fun says(state: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, state)

    @Test
    fun aRatingIsReadAsAValue() {
        composeTestRule.setContent { MyApplicationTheme { LogRating(3.5f, Modifier.testTag("bar")) } }

        bar.assertContentDescriptionEquals("3,5 sur 5")
        assertEquals("one thing to read", 0, bar.fetchSemanticsNode().children.size)
    }

    @Test
    fun theInputIsASlider() {
        showInput()
        bar.assertContentDescriptionEquals("Votre note").assert(says("Sans note")).assertHeightIsAtLeast(48.dp)

        bar.performSemanticsAction(SemanticsActions.SetProgress) { it(3.6f) }

        assertEquals(3.5f, rating)
        bar.assert(says("3,5 sur 5")).assertRangeInfoEquals(ProgressBarRangeInfo(3.5f, 0f..5f, steps = 9))
    }

    @Test
    fun tappingAndDragging_setTheHalfStarUnderTheFinger() {
        showInput()
        bar.performTouchInput { click(Offset(width * 0.05f, centerY)) }
        assertEquals(0.5f, rating)
        bar.performTouchInput { click(Offset(width * 0.75f, centerY)) }
        assertEquals(4f, rating)
        bar.performTouchInput { swipe(Offset(width * 0.75f, centerY), Offset(width * 0.25f, centerY)) }
        assertEquals(1.5f, rating)
    }

    @Test
    fun theDisplayMode_saysWhichOneIsSelected() {
        var mode by mutableStateOf(CollectionViewMode.LIST)
        composeTestRule.setContent { MyApplicationTheme { ViewModeToggle(mode, onViewModeChange = { mode = it }) } }
        val grid = composeTestRule.onNodeWithContentDescription("Afficher en grille")
        grid.assertIsNotSelected().performClick()
        grid.assertIsSelected()
    }
}
