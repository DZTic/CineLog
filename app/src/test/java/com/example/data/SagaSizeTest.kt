package com.example.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.ui.home.HomeViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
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
import java.util.concurrent.atomic.AtomicInteger

/** #165: sagas were stored one film short, so they looked watched in full too early. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SagaSizeTest {

    private lateinit var database: AppDatabase
    private lateinit var preferenceManager: PreferenceManager
    private lateinit var repository: Repository
    private val collectionRequests = AtomicInteger()
    private var isOffline = false

    @Before
    fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        preferenceManager = PreferenceManager(context)
        // DataStore is shared between tests: start from an install older than #165.
        runBlocking { preferenceManager.updateSagaSizeVersion(0) }
        val api = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(TmdbApiService::class.java)) { _, method, _ ->
            check(method.name == "getCollection") { "unexpected call: ${method.name}" }
            collectionRequests.incrementAndGet()
            if (isOffline) throw IOException("offline")
            TmdbCollectionDetail(
                id = SAGA_ID,
                name = "Trilogie",
                overview = null,
                posterPath = null,
                parts = (1..3).map { TmdbMovieResult(it, "Film $it", null, "200$it-01-01", null, null) }
            )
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
    }

    private suspend fun storedSizes() = database.sagaSizeDao().getAll().first()

    @Test
    fun openingAFilm_storesTheSizeOfTheWholeSaga() = runBlocking {
        val others = repository.getCollectionTitles(SAGA_ID, excludeTitleId = "movie_1")

        assertEquals(listOf("movie_2", "movie_3"), others.map { it.id })
        assertEquals(listOf(DbSagaSize(SAGA_ID, 3)), storedSizes())
    }

    @Test
    fun sizesStoredByEarlierVersions_areComputedAgainOnce() = runBlocking {
        database.sagaSizeDao().upsert(DbSagaSize(SAGA_ID, 2))

        assertTrue(repository.ensureSagaSizeCached(SAGA_ID))
        assertEquals(listOf(DbSagaSize(SAGA_ID, 3)), storedSizes())

        assertTrue(repository.ensureSagaSizeCached(SAGA_ID))
        assertEquals("known size: no new request", 1, collectionRequests.get())
    }

    @Test
    fun scrollingASagaBackIntoView_doesNotRepeatAFailedRequest() = runBlocking {
        isOffline = true
        val viewModel = HomeViewModel(repository, preferenceManager)

        repeat(3) {
            viewModel.ensureSagaSizeLoaded(SAGA_ID)
            Thread.sleep(200)
        }

        assertEquals(1, collectionRequests.get())
    }

    private companion object {
        const val SAGA_ID = 10
    }
}
