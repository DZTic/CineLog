package com.example.data

import kotlinx.coroutines.delay
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Collections

class UnwatchedPageCollectorTest {

    private fun title(id: String) = CineTitle(
        id = id, type = TitleType.FILM, title = id, year = "", posterUrl = null,
        synopsis = "", genres = emptyList(), voteAverage = 0f
    )

    /** 5 pages de 20 titres : page p → p_0..p_19. */
    private fun page(p: Int) = (0 until 20).map { title("${p}_$it") }

    @Test
    fun `pages of a batch are fetched concurrently`() = runTest {
        val result = collectUnwatchedPages(
            watchedIds = page(1).map { it.id }.toSet() + page(2).map { it.id },
            targetCount = 20, maxPages = 5, pagesPerBatch = 3
        ) { p -> delay(1_000); page(p) }

        assertEquals(page(3).map { it.id }, result.map { it.id })
        // 3 pages en parallèle = 1 aller-retour, contre 3 en séquentiel.
        assertEquals(1_000L, currentTime)
    }

    @Test
    fun `order is preserved and duplicates are dropped`() = runTest {
        val result = collectUnwatchedPages(emptySet(), targetCount = 25, maxPages = 5, pagesPerBatch = 3) { p ->
            delay((4 - p) * 100L) // la page 3 arrive avant la page 1
            if (p == 2) page(1) else page(p)
        }
        assertEquals(page(1).map { it.id } + page(3).take(5).map { it.id }, result.map { it.id })
    }

    @Test
    fun `stops at first empty page and respects maxPages`() = runTest {
        val requested = Collections.synchronizedList(mutableListOf<Int>())
        val stopped = collectUnwatchedPages(emptySet(), targetCount = 100, maxPages = 5, pagesPerBatch = 3) { p ->
            requested += p
            if (p == 2) emptyList() else page(p)
        }
        assertEquals(page(1).map { it.id }, stopped.map { it.id })
        assertEquals(listOf(1, 2, 3), requested.sorted())

        requested.clear()
        val capped = collectUnwatchedPages(emptySet(), targetCount = 1_000, maxPages = 5, pagesPerBatch = 3) { p ->
            requested += p; page(p)
        }
        assertEquals(100, capped.size)
        assertEquals(listOf(1, 2, 3, 4, 5), requested.sorted())
    }

    @Test
    fun `second batch only when first is not enough`() = runTest {
        val requested = Collections.synchronizedList(mutableListOf<Int>())
        collectUnwatchedPages(emptySet(), targetCount = 20, maxPages = 5, pagesPerBatch = 3) { p ->
            requested += p; page(p)
        }
        assertEquals(listOf(1, 2, 3), requested.sorted())
    }
}
