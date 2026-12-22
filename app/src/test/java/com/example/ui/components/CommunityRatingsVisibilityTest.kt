package com.example.ui.components

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import com.example.data.CineTitle
import com.example.data.TitleType
import com.example.ui.theme.MyApplicationTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CommunityRatingsVisibilityTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    // The card's description carries the rating too: a screen reader must not reveal it.
    @Test
    fun titleCard_followsTheRatingVisibility() {
        var show by mutableStateOf(true)
        val title = CineTitle(
            id = "movie_1",
            type = TitleType.FILM,
            title = "Dune",
            year = "2021",
            posterUrl = null,
            synopsis = "",
            genres = emptyList(),
            voteAverage = 4.2f
        )
        composeTestRule.setContent {
            MyApplicationTheme {
                CompositionLocalProvider(LocalShowCommunityRatings provides show) {
                    TitleCard(title = title, onClick = {})
                }
            }
        }
        val rated = hasContentDescription("note 4,2", substring = true)
        composeTestRule.onNode(rated).assertExists()

        show = false
        composeTestRule.onNode(rated).assertDoesNotExist()
        composeTestRule.onNode(hasContentDescription("Dune", substring = true)).assertExists()
    }
}
