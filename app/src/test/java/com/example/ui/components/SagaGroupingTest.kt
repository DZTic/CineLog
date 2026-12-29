package com.example.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

/** #165: a saga card only makes sense once the list holds at least two of its films. */
class SagaGroupingTest {

    private data class Entry(val titleId: String, val saga: Int?)

    private fun group(vararg entries: Entry) = entries.toList().groupBySaga(
        titleId = { it.titleId },
        collectionId = { it.saga },
        collectionName = { "Saga ${it.saga}" },
        posterUrl = { null }
    )

    @Test
    fun aSingleFilmOfASaga_staysStandalone() {
        val film = Entry("movie_1", 10)
        assertEquals(listOf(GroupedDisplay.Single(film)), group(film))
    }

    @Test
    fun theSameFilmWatchedTwice_isNotASaga() {
        val film = Entry("movie_1", 10)
        assertEquals(listOf(GroupedDisplay.Single(film), GroupedDisplay.Single(film)), group(film, film))
    }

    @Test
    fun twoFilmsOfASaga_areGroupedWithTheirRewatches() {
        val result = group(Entry("movie_1", 10), Entry("movie_1", 10), Entry("movie_2", 10), Entry("movie_3", 20), Entry("movie_4", null))

        val saga = result.filterIsInstance<GroupedDisplay.Grouped<Entry>>().single().group
        assertEquals(10, saga.collectionId)
        assertEquals(3, saga.items.size)
        assertEquals(
            listOf("movie_3", "movie_4"),
            result.filterIsInstance<GroupedDisplay.Single<Entry>>().map { it.item.titleId }
        )
    }
}
