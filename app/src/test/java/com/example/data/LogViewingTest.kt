package com.example.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * #163: logging a title used to wait for the network enrichment before taking the title off
 * the watchlist, and leaving the screen meanwhile left it "seen" and still "to watch".
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LogViewingTest {

    private lateinit var database: AppDatabase
    private lateinit var context: Context

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun repository(
        applicationScope: CoroutineScope,
        transactionRunner: com.example.data.repository.TransactionRunner = { block -> block() }
    ) = Repository(
        logDao = database.logDao(),
        watchlistDao = database.watchlistDao(),
        customListDao = database.customListDao(),
        seasonProgressDao = database.seasonProgressDao(),
        collectionCacheDao = database.collectionCacheDao(),
        sagaSizeDao = database.sagaSizeDao(),
        titleMetaCacheDao = database.titleMetaCacheDao(),
        preferenceManager = PreferenceManager(context),
        context = context,
        backupTransactionRunner = transactionRunner,
        applicationScope = applicationScope
    )

    private val entry = DbLogEntry(
        titleId = "movie_42",
        titleType = "FILM",
        titleName = "Titre",
        titlePosterUrl = null,
        dateVue = 1_700_000_000_000L,
        note = 4f,
        critique = "",
        revisionnage = false,
        spoiler = false
    )

    private suspend fun seedWatchlist() {
        database.watchlistDao().insertWatchlist(
            DbWatchlist(titleId = "movie_42", titleType = "FILM", titleName = "Titre", titlePosterUrl = null)
        )
    }

    @Test
    fun logLeavesTheWatchlistWithoutWaitingForTheNetwork() = runTest {
        seedWatchlist()
        // A scope whose dispatcher is never advanced: the enrichment can be queued, never run.
        val appJob = Job()
        val appScope = CoroutineScope(appJob + StandardTestDispatcher(testScheduler))

        repository(appScope).logViewing(entry)

        assertEquals(listOf("movie_42"), database.logDao().getAllLogsList().map { it.titleId })
        assertTrue(database.watchlistDao().getAllWatchlistList().isEmpty())
        assertEquals("enrichment is handed to the application scope", 1, appJob.children.count())
        appJob.cancel()
    }

    @Test
    fun leavingTheScreenMidSaveStillCommitsLogAndWatchlistRemoval() = runTest {
        seedWatchlist()
        val entered = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val appJob = Job()
        val repo = repository(
            applicationScope = CoroutineScope(appJob + StandardTestDispatcher(testScheduler)),
            transactionRunner = { block ->
                entered.complete(Unit)
                gate.await()
                block()
            }
        )

        val caller = launch(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) { repo.logViewing(entry) }
        entered.await()
        caller.cancel() // the ViewModel is cleared while the write is in flight
        gate.complete(Unit)
        caller.join()

        assertEquals(1, database.logDao().getAllLogsList().size)
        assertTrue(database.watchlistDao().getAllWatchlistList().isEmpty())
        appJob.cancel()
    }
}
