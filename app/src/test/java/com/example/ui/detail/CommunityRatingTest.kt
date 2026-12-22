package com.example.ui.detail

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.example.ui.components.LocalShowCommunityRatings
import com.example.ui.theme.MyApplicationTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CommunityRatingTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private var titleId by mutableStateOf("movie_1")

    private fun setContent(showRatings: Boolean) = composeTestRule.setContent {
        MyApplicationTheme {
            CompositionLocalProvider(LocalShowCommunityRatings provides showRatings) {
                CommunityRating(titleId = titleId, voteAverage = 4.2f)
            }
        }
    }

    private fun assertRevealed(revealed: Boolean) {
        val rating = composeTestRule.onNodeWithContentDescription("Note moyenne")
        val button = composeTestRule.onNodeWithTag("reveal_rating_button")
        if (revealed) {
            rating.assertExists()
            button.assertDoesNotExist()
        } else {
            rating.assertDoesNotExist()
            button.assertExists()
        }
    }

    @Test
    fun hiddenRating_isRevealedForThisTitleOnly() {
        setContent(showRatings = false)
        assertRevealed(false)

        composeTestRule.onNodeWithTag("reveal_rating_button").performClick()
        assertRevealed(true)

        titleId = "movie_2"
        assertRevealed(false)
    }

    @Test
    fun visibleRatings_needNoButton() {
        setContent(showRatings = true)
        assertRevealed(true)
    }
}
