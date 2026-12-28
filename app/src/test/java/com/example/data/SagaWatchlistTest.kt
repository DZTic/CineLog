package com.example.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** #166: "Tout ajouter" on a title page put already watched saga films back in the watchlist. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SagaWatchlistTest {

    private lateinit var database: AppDatabase
    private lateinit var repository: Repository

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = Repository(
            logDao = database.logDao(),
            watchlistDao = database.watchlistDao(),
            customListDao = database.customListDao(),
            seasonProgressDao = database.seasonProgressDao(),
            collectionCacheDao = database.collectionCacheDao(),
            sagaSizeDao = database.sagaSizeDao(),
            titleMetaCacheDao = database.titleMetaCacheDao(),
            preferenceManager = PreferenceManager(context),
            context = context
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun film(id: Int) = CineTitle(
        id = "movie_$id",
        type = TitleType.FILM,
        title = "Film $id",
        year = "2001",
        posterUrl = null,
        synopsis = "",
        genres = emptyList(),
        voteAverage = 7f
    )

    @Test
    fun addingAWholeSaga_skipsWatchedFilmsAndKeepsExistingEntries() = runTest {
        database.logDao().insertLog(
            DbLogEntry(
                titleId = "movie_1",
                titleType = "FILM",
                titleName = "Film 1",
                titlePosterUrl = null,
                dateVue = 1_000L,
                note = 4f,
                critique = "",
                revisionnage = false,
                spoiler = false
            )
        )
        database.watchlistDao().insertWatchlist(
            DbWatchlist(
                titleId = "movie_2",
                titleType = "FILM",
                titleName = "Film 2",
                titlePosterUrl = null,
                dateAdded = 42L
            )
        )

        repository.addAllToWatchlist(listOf(film(1), film(2), film(3)))

        val watchlist = database.watchlistDao().getAllWatchlistList().associateBy { it.titleId }
        assertEquals(setOf("movie_2", "movie_3"), watchlist.keys)
        assertEquals("existing entry untouched", 42L, watchlist.getValue("movie_2").dateAdded)
    }
}
