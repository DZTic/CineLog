package com.example.ui.profile

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import com.example.data.MonthPoint
import com.example.data.ProfileStats
import com.example.ui.theme.MyApplicationTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** #164: every bar was painted at full height whatever its count (0, 0, 0, 17, 20, 44). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class MonthlyActivityCardTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun barHeightsFollowTheCounts() {
        val counts = listOf(0, 0, 0, 17, 20, 44)
        val stats = ProfileStats(
            monthlySeries = counts.mapIndexed { i, c -> MonthPoint(2026, i, c, if (c > 0) 4f else 0f) }
        )
        composeTestRule.setContent {
            MyApplicationTheme { MonthlyActivityCard(stats = stats) }
        }

        val heights = composeTestRule.onAllNodesWithTag("activity_bar")
            .fetchSemanticsNodes().map { it.size.height }

        assertEquals(6, heights.size)
        assertEquals(listOf(0, 0, 0), heights.take(3))
        val full = heights[5]
        assertTrue("tallest bar must be drawn", full > 0)
        assertEquals(17f / 44f, heights[3].toFloat() / full, 0.02f)
        assertEquals(20f / 44f, heights[4].toFloat() / full, 0.02f)
    }
}
