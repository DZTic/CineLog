package com.example.ui.watchlist

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppDatabase
import com.example.data.DbWatchlist
import com.example.data.PreferenceManager
import com.example.data.Repository
import com.example.data.TmdbApiService
import com.example.data.TmdbGenre
import com.example.data.TmdbMovieDetail
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.lang.reflect.Proxy
import java.util.Collections
import java.util.concurrent.Executors

/** #186: metadata backfill of the watchlist. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WatchlistBackfillTest {

    private lateinit var database: AppDatabase
    private lateinit var preferenceManager: PreferenceManager
    private lateinit var repository: Repository
    private val mainThread = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val requested = Collections.synchronizedList(mutableListOf<Int>())
    @Volatile private var offlineIds = emptySet<Int>()

    @Before
    fun setup() {
        // A real thread: with a test dispatcher, the delays of the refresh would never elapse.
        Dispatchers.setMain(mainThread)
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        preferenceManager = PreferenceManager(context)
        val api = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(TmdbApiService::class.java)) { _, method, args ->
            check(method.name == "getMovieDetail") { "unexpected call: ${method.name}" }
            val id = args[0] as Int
            requested += id
            if (id in offlineIds) throw IOException("offline")
            // Movie 9 has no known release date.
            TmdbMovieDetail(id, "Film $id", null, if (id == 9) null else "200$id-01-01", null, 8f, listOf(TmdbGenre(1, "Drame")), 90, null)
        } as TmdbApiService
        repository = Repository(
            logDao = database.logDao(),
            watchlistDao = database.watchlistDao(),
            customListDao = database.customListDao(),
            seasonProgressDao = database.seasonProgressDao(),
            collectionCacheDao = database.collectionCacheDao(),
            sagaSizeDao = database.sagaSizeDao(),
            titleMetaCacheDao = database.titleMetaCacheDao(),
            preferenceManager = preferenceManager,
            context = context,
            tmdbApiOverride = api
        )
    }

    @After
    fun tearDown() {
        database.close()
        Dispatchers.resetMain()
        mainThread.close()
    }

    private suspend fun insertIncomplete(vararg ids: Int) = database.watchlistDao().insertWatchlists(
        ids.map { DbWatchlist(titleId = "movie_$it", titleType = "FILM", titleName = "Film $it", titlePosterUrl = null, dateAdded = it.toLong()) }
    )

    private suspend fun years() = database.watchlistDao().getAllWatchlistList().associate { it.titleId to it.titleYear }

    @Test
    fun aBatch_isWrittenAtOnce_andReportsFailures() = runBlocking {
        insertIncomplete(1, 2, 3, 4, 5)
        offlineIds = setOf(3)
        val emissions = Collections.synchronizedList(mutableListOf<List<DbWatchlist>>())
        val collector = launch(Dispatchers.IO) { repository.allWatchlist.collect { emissions += it } }
        withTimeout(5_000) { while (emissions.isEmpty()) delay(10) }

        val failed = repository.backfillWatchlistMetadata((1..5).map { "movie_$it" })
        delay(500)
        collector.cancel()

        assertEquals(setOf("movie_3"), failed)
        assertEquals(
            mapOf("movie_1" to "2001", "movie_2" to "2002", "movie_3" to null, "movie_4" to "2004", "movie_5" to "2005"),
            years()
        )
        assertEquals("one update of the grid for the whole batch", 2, emissions.size)
    }

    @Test
    fun refresh_retriesOnlyWhatFailed() = runBlocking {
        insertIncomplete(1, 2)
        offlineIds = setOf(2)
        val viewModel = WatchlistViewModel(repository, preferenceManager, sharingStarted = SharingStarted.Eagerly)
        val entries = viewModel.uiState.first { it.unwatchedEntries.size == 2 }.unwatchedEntries
        viewModel.backfillWatchlistMetadata(entries)!!.join()
        assertEquals("2001", years()["movie_1"])
        assertEquals(null, years()["movie_2"])
        viewModel.uiState.first { state -> state.unwatchedEntries.any { it.titleYear == "2001" } }

        offlineIds = emptySet()
        requested.clear()
        viewModel.refreshWatchlist()
        assertTrue(viewModel.watchlistRefreshing.value)
        withTimeout(5_000) { viewModel.watchlistRefreshing.first { !it } }

        assertEquals(listOf(2), requested.toList())
        assertEquals("2002", years()["movie_2"])
    }

    @Test
    fun unknownYear_isNotOfferedAsAFilter() = runBlocking {
        insertIncomplete(1, 2, 9)
        repository.backfillWatchlistMetadata(listOf("movie_1", "movie_2", "movie_9"))
        assertEquals("N/A", years()["movie_9"])

        val viewModel = WatchlistViewModel(repository, preferenceManager, sharingStarted = SharingStarted.Eagerly)
        val state = withTimeout(5_000) { viewModel.uiState.first { it.unwatchedEntries.size == 3 } }

        assertEquals(listOf("2002", "2001"), state.availableYears)
    }
}
