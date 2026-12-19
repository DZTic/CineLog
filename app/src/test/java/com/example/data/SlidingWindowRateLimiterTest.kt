package com.example.data

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** #162: Jikan was paced at one call every 350 ms (≈171/min) against a 60/min quota. */
class SlidingWindowRateLimiterTest {

    private class FakeClock {
        var now = 0L
        val sleeps = mutableListOf<Long>()
        val sleep: suspend (Long) -> Unit = { sleeps += it; now += it }
    }

    private suspend fun SlidingWindowRateLimiter.acquireTimes(clock: FakeClock, n: Int): List<Long> =
        List(n) { acquire(); clock.now }

    @Test
    fun burstUpToThePerSecondLimitThenWaits() = runTest {
        val clock = FakeClock()
        val limiter = SlidingWindowRateLimiter(
            listOf(SlidingWindowRateLimiter.Window(3, 1_000L)), clock = { clock.now }, sleep = clock.sleep
        )
        val times = limiter.acquireTimes(clock, 7)
        assertEquals(listOf(0L, 0L, 0L, 1_000L, 1_000L, 1_000L, 2_000L), times)
    }

    @Test
    fun jikanWindowsNeverExceedSixtyRequestsPerMinuteNorThreePerSecond() = runTest {
        val clock = FakeClock()
        val limiter = SlidingWindowRateLimiter(Repository.JIKAN_RATE_WINDOWS, clock = { clock.now }, sleep = clock.sleep)
        val times = limiter.acquireTimes(clock, 200)

        times.forEach { t ->
            assertTrue("> 60 in a minute at $t", times.count { it in t until t + 60_000L } <= 60)
            assertTrue("> 3 in a second at $t", times.count { it in t until t + 1_000L } <= 3)
        }
        // Still uses most of the quota: 200 requests take a bit over 3 minutes, not 70 s.
        assertTrue(times.last() in 180_000L..240_000L)
    }

    @Test
    fun proxyEnrichmentStaysUnderTheWorkerQuota() = runTest {
        val clock = FakeClock()
        val limiter = SlidingWindowRateLimiter(Repository.PROXY_ENRICH_RATE_WINDOWS, clock = { clock.now }, sleep = clock.sleep)
        val times = limiter.acquireTimes(clock, 120)
        times.forEach { t -> assertTrue(times.count { it in t until t + 60_000L } <= 40) }
    }

    @Test
    fun noWaitWhenRequestsAreSpacedOut() = runTest {
        val clock = FakeClock()
        val limiter = SlidingWindowRateLimiter(
            listOf(SlidingWindowRateLimiter.Window(1, 500L)), clock = { clock.now }, sleep = clock.sleep
        )
        repeat(5) {
            limiter.acquire()
            clock.now += 600L
        }
        assertTrue(clock.sleeps.isEmpty())
    }
}
