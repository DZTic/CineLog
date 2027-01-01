package com.example.data

import android.os.Looper
import androidx.lifecycle.ViewModel
import com.example.FakeBackend
import com.example.ui.detail.DetailViewModel
import com.example.ui.discover.DiscoverViewModel
import com.example.ui.home.HomeViewModel
import com.example.ui.profile.ProfileViewModel
import com.example.ui.saga.SagaDetailViewModel
import com.example.ui.watchlist.WatchlistViewModel
import com.example.util.NetworkMonitor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList

/** #185: whole tables were read for a counter, and a saga was written one film at a time. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TableReadsTest {

    private val tableReads = CopyOnWriteArrayList<String>()
    private val viewModels = mutableListOf<ViewModel>()

    private fun <T> Flow<T>.recordedAs(table: String) = onStart { tableReads += table }

    private val backend = FakeBackend(
        wrapLogDao = { dao ->
            object : LogDao by dao {
                override fun getAllLogs() = dao.getAllLogs().recordedAs("logs")
            }
        },
        wrapWatchlistDao = { dao ->
            object : WatchlistDao by dao {
                override fun getAllWatchlist() = dao.getAllWatchlist().recordedAs("watchlist")
            }
        },
        wrapCustomListDao = { dao ->
            object : CustomListDao by dao {
                override fun getAllCustomLists() = dao.getAllCustomLists().recordedAs("lists")
            }
        }
    ) { name, _ ->
        check(name == "getCollection") { "unexpected call: $name" }
        TmdbCollectionDetail(7, "Saga", null, null, (1..5).map {
            TmdbMovieResult(it, "Film $it", null, "198$it-01-01", null, null)
        })
    }
    private val repository = backend.repository

    @After
    fun tearDown() = backend.close(*viewModels.toTypedArray())

    private fun <T : ViewModel> T.tracked() = also { viewModels += it }

    private fun log(id: Int, titleId: String, type: String = "FILM", note: Float = 4f) = DbLogEntry(
        id = id, titleId = titleId, titleType = type, titleName = titleId, titlePosterUrl = null,
        dateVue = id * 1000L, note = note, critique = "", revisionnage = id > 90, spoiler = false
    )

    private fun waitUntil(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) { "timeout" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
    }

    /** Observes a ViewModel's state, as a screen does, until it satisfies [condition]. */
    private fun <T> StateFlow<T>.awaitOnMain(condition: (T) -> Boolean) {
        val scope = CoroutineScope(Dispatchers.Default)
        scope.launch { collect {} }
        try {
            waitUntil { condition(value) }
        } finally {
            scope.cancel()
        }
    }

    private fun <T> StateFlow<T>.awaitOnMain(expected: T & Any) = awaitOnMain { it == expected }

    private fun <T> Flow<T>.await(condition: (T) -> Boolean): T =
        runBlocking(Dispatchers.Default) { withTimeout(5_000) { first(condition) } }

    private fun fill() = runBlocking {
        backend.database.logDao().insertLogs(listOf(log(1, "movie_1"), log(91, "movie_1"), log(2, "tv_2", "SERIE")))
        backend.database.watchlistDao().insertWatchlists(
            listOf(DbWatchlist("movie_1", "FILM", "1", null), DbWatchlist("movie_3", "FILM", "3", null))
        )
        backend.database.customListDao().insertCustomList(DbCustomList(name = "Favoris", description = ""))
    }

    @Test
    fun sagaAndDiscover_readNoWholeTable() {
        fill()
        val network = object : NetworkMonitor {
            override val isOnline: Flow<Boolean> = flowOf(false)
        }
        val saga = SagaDetailViewModel(repository).tracked()
        val discover = DiscoverViewModel(repository, network).tracked()

        saga.watchedTitleIds.awaitOnMain(setOf("movie_1", "tv_2"))
        saga.watchlistTitleIds.awaitOnMain(setOf("movie_1", "movie_3"))
        discover.watchedTitleIds.awaitOnMain(setOf("movie_1", "tv_2"))
        discover.watchlistTitleIds.awaitOnMain(setOf("movie_1", "movie_3"))

        assertEquals(emptyList<String>(), tableReads)
    }

    @Test
    fun detail_readsOnlyWhatItShows() {
        fill()
        val detail = DetailViewModel(repository).tracked()
        detail.loadTitleDetail("movie_3")

        detail.isInWatchlist.awaitOnMain(true)
        runBlocking { backend.database.watchlistDao().deleteFromWatchlist("movie_3") }
        detail.isInWatchlist.awaitOnMain(false)

        assertEquals(emptyList<String>(), tableReads)
    }

    @Test
    fun homeProfileAndWatchlist_readOnlyTheTableTheyShow() {
        fill()
        val home = HomeViewModel(repository, backend.preferenceManager).tracked()
        home.uiState.awaitOnMain { it.watchlistCount == 2 && it.watchedCount == 2 }
        assertEquals(listOf("logs"), tableReads)

        tableReads.clear()
        val watchlist = WatchlistViewModel(repository, backend.preferenceManager).tracked()
        watchlist.uiState.awaitOnMain { it.totalUnwatchedCount == 1 }
        assertEquals(listOf("watchlist"), tableReads)

        tableReads.clear()
        val profile = ProfileViewModel(repository).tracked()
        profile.customListCount.awaitOnMain(1)
        profile.profileStats.awaitOnMain { it?.totalLogs == 3 }
        assertEquals(setOf("logs"), tableReads.toSet())
    }

    @Test
    fun aSaga_isCachedInOneWrite() {
        val sizes = CopyOnWriteArrayList<Int>()
        val scope = CoroutineScope(Dispatchers.Default)
        scope.launch { repository.collectionCache.collect { sizes += it.size } }
        repository.collectionCache.await { it.isEmpty() }
        waitUntil { sizes.isNotEmpty() }

        runBlocking { repository.getSagaDetail(7) }
        repository.collectionCache.await { it.size == 5 }
        waitUntil { sizes.last() == 5 }
        scope.cancel()

        assertEquals(listOf(0, 5), sizes)
        assertEquals(listOf(DbSagaSize(7, 5)), repository.sagaSizeCache.await { it.isNotEmpty() })
    }

    @Test
    fun editingAReview_doesNotNotifyTheWatchedTitles() {
        fill()
        val emissions = CopyOnWriteArrayList<Set<String>>()
        val scope = CoroutineScope(Dispatchers.Default)
        scope.launch { repository.watchedTitleIds.collect { emissions += it } }
        waitUntil { emissions.isNotEmpty() }

        runBlocking { backend.database.logDao().insertLog(log(1, "movie_1").copy(critique = "Relu")) }
        repository.allLogs.await { logs -> logs.any { it.critique == "Relu" } }
        Thread.sleep(200)
        runBlocking { backend.database.logDao().insertLog(log(3, "movie_5")) }
        waitUntil { emissions.last().size == 3 }
        scope.cancel()

        assertEquals(listOf(setOf("movie_1", "tv_2"), setOf("movie_1", "tv_2", "movie_5")), emissions)
    }

    @Test
    fun profileStats_holdTheTypesAndTheScores() {
        val stats = repository.getProfileStats(
            listOf(
                log(1, "movie_1", note = 4f), log(91, "movie_1", note = 4.5f), log(2, "tv_2", "SERIE", note = 4f),
                log(3, "anime_3", "ANIME", note = UNRATED), log(4, "movie_4", note = 0.5f), log(5, "movie_5", note = 5f)
            )
        )

        assertEquals(mapOf(TitleType.FILM to 3, TitleType.SERIE to 1, TitleType.ANIME to 1), stats.titlesByType)
        assertEquals(5, stats.distinctTitles)
        assertEquals(1, stats.rewatchCount)
        assertEquals((1..10).map { it / 2f }, stats.scoreDistribution.map { it.first })
        assertEquals(listOf(1, 0, 0, 0, 0, 0, 0, 2, 1, 1), stats.scoreDistribution.map { it.second })
    }
}
