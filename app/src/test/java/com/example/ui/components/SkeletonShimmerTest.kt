package com.example.ui.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.test.junit4.createComposeRule
import com.example.ui.theme.MyApplicationTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** #175: every skeleton was recomposed on every frame of the shimmer. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class SkeletonShimmerTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun theAnimation_runsWithoutRecomposingTheSkeleton() {
        // Infinite animations only run while the clock is driven by hand.
        composeTestRule.mainClock.autoAdvance = false
        var compositions = 0
        lateinit var shimmer: Shimmer
        composeTestRule.setContent {
            MyApplicationTheme {
                shimmer = rememberShimmer()
                SkeletonStatCard(
                    // Evaluated again each time the card is recomposed.
                    modifier = Modifier.composed { compositions++; this },
                    shimmer = shimmer
                )
            }
        }
        composeTestRule.mainClock.advanceTimeByFrame()
        val offsets = mutableSetOf<Float>()

        repeat(20) {
            composeTestRule.mainClock.advanceTimeByFrame()
            offsets += shimmer.offset.value
        }

        assertTrue("the shimmer moves: $offsets", offsets.size > 10)
        assertEquals(1, compositions)
    }
}
