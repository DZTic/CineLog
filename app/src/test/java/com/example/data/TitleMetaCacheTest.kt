package com.example.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * #154: title metadata used to be purged after 14 days and never reloaded, so the Profile
 * stats ended up covering a fraction of the logged titles.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TitleMetaCacheTest {

    private lateinit var database: AppDatabase
    private lateinit var repository: Repository

    private val now = System.currentTimeMillis()
    private val sixtyDaysAgo = now - 60L * 24 * 60 * 60 * 1000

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

    // IDs with an unknown prefix make getTitleDetail fail fast, without any network call:
    // this simulates being offline / the API refusing the refresh.
    private fun log(id: Int, titleId: String) = DbLogEntry(
        id = id,
        titleId = titleId,
        titleType = "FILM",
        titleName = "Titre $id",
        titlePosterUrl = null,
        dateVue = now,
        note = 4f,
        critique = "",
        revisionnage = false,
        spoiler = false
    )

    private fun meta(titleId: String, genres: String, cachedAt: Long) = DbTitleMetaCache(
        titleId = titleId,
        genres = genres,
        studioOrDirector = "Réalisateur",
        voteAverage = 7f,
        runtime = 120,
        cachedAt = cachedAt
    )

    @Test
    fun loadingTheCacheNoLongerPurgesOldMetadata() = runTest {
        val dao = database.titleMetaCacheDao()
        dao.upsertAll(listOf(meta("offline_1", "Drame", sixtyDaysAgo), meta("offline_2", "Action", now)))

        repository.loadTitleMetaCacheFromDb()

        assertEquals(2, dao.getAllList().size)
        val stats = repository.getProfileStats(listOf(log(1, "offline_1"), log(2, "offline_2")), emptyList())
        assertEquals(2, stats.titlesWithMetadata)
        assertEquals(2, stats.distinctTitles)
        assertEquals(240, stats.totalRuntimeMinutes)
        assertEquals(setOf("Drame", "Action"), stats.topGenres.map { it.first }.toSet())
    }

    @Test
    fun actorsCachedAsDirectorsBefore141_areDroppedOnceAndMarkedStale() = runTest {
        // DataStore is shared between tests: start from a pre-#141 install.
        PreferenceManager(ApplicationProvider.getApplicationContext()).updateTitleMetaVersion(0)
        val dao = database.titleMetaCacheDao()
        dao.upsertAll(
            listOf(
                meta("movie_1", "Drame", now).copy(studioOrDirector = "Acteur A, Acteur B, Acteur C"),
                meta("anime_2", "Action", now).copy(studioOrDirector = "Madhouse")
            )
        )

        repository.loadTitleMetaCacheFromDb()

        val movie = dao.getByTitleId("movie_1")!!
        assertEquals(null, movie.studioOrDirector)
        assertEquals("genres are kept for the stats", "Drame", movie.genres)
        assertEquals("marked stale so it gets refreshed", 1L, movie.cachedAt)
        assertEquals("Jikan studios were right", "Madhouse", dao.getByTitleId("anime_2")!!.studioOrDirector)

        // One-shot: a fresh value written afterwards is not wiped again.
        dao.upsert(movie.copy(studioOrDirector = "Christopher Nolan", cachedAt = now))
        repository.loadTitleMetaCacheFromDb()
        assertEquals("Christopher Nolan", dao.getByTitleId("movie_1")!!.studioOrDirector)
    }

    @Test
    fun staleMetadataIsStillServedWhenItsRefreshFails() = runTest {
        val dao = database.titleMetaCacheDao()
        dao.upsert(meta("offline_1", "Drame", sixtyDaysAgo))
        val logs = listOf(log(1, "offline_1"), log(2, "offline_2"))

        repository.enrichLogMetadata(logs)

        val stats = repository.getProfileStats(logs, emptyList())
        assertEquals(listOf("Drame" to 1), stats.topGenres)
        assertEquals(1, stats.titlesWithMetadata)
        assertEquals(2, stats.distinctTitles)
        val kept = dao.getByTitleId("offline_1")
        assertNotNull(kept)
        assertEquals(sixtyDaysAgo, kept!!.cachedAt)
    }

    /** SQLite before 3.32 (Android 11 and below) refuses more than 999 variables per query (#179). */
    @Test
    fun enrichingMoreThan999Titles_splitsTheCacheQuery() = runTest {
        val dao = database.titleMetaCacheDao()
        val querySizes = mutableListOf<Int>()
        val recordingDao = object : TitleMetaCacheDao by dao {
            override suspend fun getByTitleIds(titleIds: List<String>): List<DbTitleMetaCache> {
                querySizes += titleIds.size
                return dao.getByTitleIds(titleIds)
            }
        }
        val context = ApplicationProvider.getApplicationContext<Context>()
        val recordingRepository = Repository(
            logDao = database.logDao(),
            watchlistDao = database.watchlistDao(),
            customListDao = database.customListDao(),
            seasonProgressDao = database.seasonProgressDao(),
            collectionCacheDao = database.collectionCacheDao(),
            sagaSizeDao = database.sagaSizeDao(),
            titleMetaCacheDao = recordingDao,
            preferenceManager = PreferenceManager(context),
            context = context
        )
        val logs = (1..1_200).map { log(it, "offline_$it") }
        dao.upsertAll(logs.map { meta(it.titleId, "Drame", now) })

        recordingRepository.enrichLogMetadata(logs)

        assertEquals(1_200, querySizes.sum())
        assertTrue("query sizes: $querySizes", querySizes.all { it <= 999 })
        assertEquals(1_200, recordingRepository.getProfileStats(logs, emptyList()).titlesWithMetadata)
    }
}
