package com.example.data

import androidx.paging.PagingSource
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DiscoverPagingSourceTest {

    private fun title(id: String) = CineTitle(
        id = id,
        type = TitleType.FILM,
        title = id,
        year = "2024",
        posterUrl = null,
        synopsis = "",
        genres = emptyList(),
        voteAverage = 4f
    )

    private fun page(vararg ids: String) = ids.map(::title)

    private fun source(
        watched: Set<String> = emptySet(),
        fetch: suspend (Int) -> List<CineTitle>
    ) = DiscoverPagingSource(fetchPage = fetch, watchedTitleIds = { watched })

    private suspend fun DiscoverPagingSource.append(key: Int?, loadSize: Int = 3) =
        load(
            if (key == null) PagingSource.LoadParams.Refresh(null, loadSize, false)
            else PagingSource.LoadParams.Append(key, loadSize, false)
        )

    // --- #155: errors must not end the list ---

    @Test
    fun networkErrorWithNothingLoaded_isAnError_notAnEndOfList() = runTest {
        val result = source { throw IOException("offline") }.append(null)

        assertTrue(result is PagingSource.LoadResult.Error)
    }

    @Test
    fun networkErrorAfterSomePages_keepsThemAndRetriesTheFailedPage() = runTest {
        val result = source { p ->
            when (p) {
                1 -> page("a", "b")
                else -> throw IOException("HTTP 504")
            }
        }.append(null, loadSize = 15) as PagingSource.LoadResult.Page

        assertEquals(listOf("a", "b"), result.data.map { it.id })
        assertEquals(2, result.nextKey)
    }

    @Test
    fun emptyPage_endsTheList() = runTest {
        val result = source { emptyList() }.append(null) as PagingSource.LoadResult.Page

        assertTrue(result.data.isEmpty())
        assertNull(result.nextKey)
    }

    // --- #153: duplicates across loads ---

    @Test
    fun overlappingPagesAcrossLoads_neverEmitTheSameIdTwice() = runTest {
        // One load reads at least 15 titles, so 15-title pages make each load cover one page.
        // TMDB popularity shifts between calls: t14 and t15 come back at the top of page 2.
        val pages = mapOf(
            1 to (1..15).map { title("t$it") },
            2 to (14..28).map { title("t$it") },
            3 to emptyList()
        )
        val source = source { p -> pages.getValue(p) }

        val first = source.append(null) as PagingSource.LoadResult.Page
        assertEquals(15, first.data.size)
        assertNull("append-only paging", first.prevKey)
        val second = source.append(first.nextKey) as PagingSource.LoadResult.Page
        assertNull("append-only paging", second.prevKey)
        assertNull("an empty page ends the list", second.nextKey)

        val emitted = (first.data + second.data).map { it.id }
        assertEquals((1..28).map { "t$it" }, emitted)
    }

    @Test
    fun watchedTitlesAreStillSkipped() = runTest {
        val result = source(watched = setOf("b")) { p ->
            if (p == 1) page("a", "b", "c") else emptyList()
        }.append(null) as PagingSource.LoadResult.Page

        assertEquals(listOf("a", "c"), result.data.map { it.id })
    }

    @Test
    fun firstAvailableTitles_rethrowsWhenEverySourceFails() = runTest {
        val error = runCatching {
            firstAvailableTitles(
                "test",
                TitleSource("a") { throw IOException("a down") },
                TitleSource("b") { throw IOException("b down") }
            )
        }.exceptionOrNull()

        assertNotNull(error)
        assertEquals("b down", error!!.message)
    }

    @Test
    fun firstAvailableTitles_fallsThroughFailuresAndEmptyResults() = runTest {
        val items = firstAvailableTitles(
            "test",
            TitleSource("down") { throw IOException("down") },
            TitleSource("empty") { emptyList() },
            TitleSource("ok") { page("x") }
        )
        assertEquals(listOf("x"), items.map { it.id })

        val empty = firstAvailableTitles(
            "test",
            TitleSource("down") { throw IOException("down") },
            TitleSource("empty") { emptyList() }
        )
        assertTrue("an answering source with no results is a real end of list", empty.isEmpty())
    }
}
