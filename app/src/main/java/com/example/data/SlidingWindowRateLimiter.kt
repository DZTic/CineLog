package com.example.data

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Sliding-window rate limiter for coroutines (#162). [acquire] suspends with a cancellable
 * `delay` (no blocked OkHttp thread) until one more request fits in every [Window]: unlike a
 * fixed interval between calls, this honours both a per-second and a per-minute quota.
 */
class SlidingWindowRateLimiter(
    private val windows: List<Window>,
    private val clock: () -> Long = System::currentTimeMillis,
    private val sleep: suspend (Long) -> Unit = { delay(it) }
) {
    data class Window(val maxRequests: Int, val durationMs: Long) {
        init {
            require(maxRequests > 0 && durationMs > 0)
        }
    }

    init {
        require(windows.isNotEmpty())
    }

    private val mutex = Mutex()
    private val history = ArrayDeque<Long>()
    private val longestWindowMs = windows.maxOf { it.durationMs }

    suspend fun acquire() = mutex.withLock {
        while (true) {
            val now = clock()
            while (history.isNotEmpty() && now - history.first() >= longestWindowMs) history.removeFirst()
            val waitMs = windows.maxOf { window -> waitFor(window, now) }
            if (waitMs <= 0L) {
                history.addLast(now)
                return@withLock
            }
            sleep(waitMs)
        }
    }

    /** Time until the oldest request blocking [window] leaves it (0 when there is room). */
    private fun waitFor(window: Window, now: Long): Long {
        val inWindow = history.filter { now - it < window.durationMs }
        if (inWindow.size < window.maxRequests) return 0L
        return inWindow[inWindow.size - window.maxRequests] + window.durationMs - now
    }
}
