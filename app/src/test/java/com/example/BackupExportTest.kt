package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BackupExportTest {

    private lateinit var testContext: Context

    @Before
    fun setup() {
        testContext = ApplicationProvider.getApplicationContext<Context>()
    }

    private class FakeLogDao : LogDao {
        override fun observeWatchedTitleIds(): Flow<List<String>> = flowOf(emptyList())
        override suspend fun hasLogs(): Boolean = false
        val logs = mutableListOf<DbLogEntry>()
        override fun getAllLogs(): Flow<List<DbLogEntry>> = flowOf(logs)
        override suspend fun getAllLogsList(): List<DbLogEntry> = logs
        override suspend fun getWatchedTitleIds(): List<String> = logs.map { it.titleId }.distinct()
        override fun getLogsForTitle(titleId: String): Flow<List<DbLogEntry>> = flowOf(emptyList())
        override suspend fun insertLog(entry: DbLogEntry) { logs.add(entry) }
        override suspend fun insertLogs(entries: List<DbLogEntry>) { logs.addAll(entries) }
        override suspend fun deleteLogById(id: Int) { logs.removeAll { it.id == id } }
    }

    private class FakeWatchlistDao : WatchlistDao {
        override fun observeCount(): Flow<Int> = flowOf(0)
        override fun observeTitleIds(): Flow<List<String>> = flowOf(emptyList())
        val watchlist = mutableListOf<DbWatchlist>()
        override fun getAllWatchlist(): Flow<List<DbWatchlist>> = flowOf(watchlist)
        override suspend fun getAllWatchlistList(): List<DbWatchlist> = watchlist
        override fun isInWatchlist(titleId: String): Flow<Boolean> = flowOf(false)
        override suspend fun insertWatchlist(item: DbWatchlist) { watchlist.add(item) }
        override suspend fun insertWatchlists(items: List<DbWatchlist>) { watchlist.addAll(items) }
        override suspend fun deleteFromWatchlist(titleId: String) { watchlist.removeAll { it.titleId == titleId } }
        override suspend fun getExistingTitleIds(titleIds: List<String>): List<String> = watchlist.filter { it.titleId in titleIds }.map { it.titleId }
        override suspend fun updateWatchlistMetadata(titleId: String, year: String?, genres: String?, voteAverage: Float?) {}
    }

    private class FakeCustomListDao : CustomListDao {
        override fun observeCount(): Flow<Int> = flowOf(0)
        val lists = mutableListOf<DbCustomList>()
        val titles = mutableListOf<DbCustomListTitle>()
        override fun getAllCustomLists(): Flow<List<DbCustomList>> = flowOf(lists)
        override suspend fun getAllCustomListsList(): List<DbCustomList> = lists
        override fun getCustomListById(listId: Int): Flow<DbCustomList?> = flowOf(lists.find { it.id == listId })
        override suspend fun insertCustomList(list: DbCustomList): Long {
            val id = if (list.id == 0) lists.size + 1 else list.id
            val toAdd = list.copy(id = id)
            lists.add(toAdd)
            return id.toLong()
        }
        override suspend fun insertCustomLists(lists: List<DbCustomList>) {
            this.lists.addAll(lists)
        }
        override suspend fun deleteCustomListById(listId: Int) {
            lists.removeAll { it.id == listId }
            titles.removeAll { it.listId == listId }
        }
        override fun getCustomListTitles(listId: Int): Flow<List<DbCustomListTitle>> =
            flowOf(titles.filter { it.listId == listId })
        override suspend fun getAllCustomListTitlesList(): List<DbCustomListTitle> = titles
        override suspend fun insertCustomListTitle(title: DbCustomListTitle) { titles.add(title) }
        override suspend fun insertCustomListTitles(titles: List<DbCustomListTitle>) { this.titles.addAll(titles) }
        override suspend fun deleteCustomListTitleById(id: Int) { titles.removeAll { it.id == id } }
        override suspend fun deleteCustomListTitlesForList(listId: Int) { titles.removeAll { it.listId == listId } }
        override suspend fun updateCustomListTitleOrder(id: Int, newOrderIndex: Int) {
            val idx = titles.indexOfFirst { it.id == id }
            if (idx >= 0) titles[idx] = titles[idx].copy(orderIndex = newOrderIndex)
        }
    }

    private class FakeSeasonProgressDao : SeasonProgressDao {
        val progress = mutableListOf<DbSeasonProgress>()
        override fun getForTitle(titleId: String): Flow<List<DbSeasonProgress>> =
            flowOf(progress.filter { it.titleId == titleId })
        override suspend fun getAllSeasonProgressList(): List<DbSeasonProgress> = progress
        override suspend fun upsert(progress: DbSeasonProgress) {
            this.progress.removeAll { it.titleId == progress.titleId && it.seasonNumber == progress.seasonNumber }
            this.progress.add(progress)
        }
        override suspend fun upsertAll(progresses: List<DbSeasonProgress>) {
            progresses.forEach { upsert(it) }
        }
        override suspend fun deleteForSeason(titleId: String, seasonNumber: Int) {
            progress.removeAll { it.titleId == titleId && it.seasonNumber == seasonNumber }
        }
    }

    private class FakeCollectionCacheDao : CollectionCacheDao {
        override suspend fun upsertAll(entries: List<DbCollectionCache>) {}
        val list = mutableListOf<DbCollectionCache>()
        override fun getAll(): Flow<List<DbCollectionCache>> = flowOf(list)
        override suspend fun upsert(entry: DbCollectionCache) {
            list.removeAll { it.titleId == entry.titleId }
            list.add(entry)
        }
        override suspend fun deleteExpired(threshold: Long) {
            list.removeAll { it.cachedAt < threshold }
        }
    }

    private class FakeTitleMetaCacheDao : TitleMetaCacheDao {
        val metaMap = mutableMapOf<String, DbTitleMetaCache>()
        override fun getAllFlow(): Flow<List<DbTitleMetaCache>> = flowOf(metaMap.values.toList())
        override suspend fun getAllList(): List<DbTitleMetaCache> = metaMap.values.toList()
        override suspend fun getByTitleId(titleId: String): DbTitleMetaCache? = metaMap[titleId]
        override suspend fun getByTitleIds(titleIds: List<String>): List<DbTitleMetaCache> =
            titleIds.mapNotNull { metaMap[it] }
        override suspend fun upsert(entry: DbTitleMetaCache) { metaMap[entry.titleId] = entry }
        override suspend fun upsertAll(entries: List<DbTitleMetaCache>) {
            entries.forEach { metaMap[it.titleId] = it }
        }
        override suspend fun invalidateTmdbDirectors() {
            metaMap.replaceAll { id, meta ->
                if (id.startsWith("movie_") || id.startsWith("tv_")) meta.copy(studioOrDirector = null, cachedAt = 1) else meta
            }
        }
    }

    private class FakeSagaSizeDao : SagaSizeDao {
        override fun getAll(): Flow<List<DbSagaSize>> = flowOf(emptyList())
        override suspend fun exists(collectionId: Int) = false
        override suspend fun upsert(entry: DbSagaSize) {}
        override suspend fun deleteAll() {}
    }

    @Test
    fun testJsonExportAndImport() = runBlocking {
        val logDao = FakeLogDao()
        val watchlistDao = FakeWatchlistDao()
        val customListDao = FakeCustomListDao()
        val seasonProgressDao = FakeSeasonProgressDao()

        logDao.logs.add(
            DbLogEntry(
                id = 1,
                titleId = "movie_100",
                titleType = "FILM",
                titleName = "Inception",
                titlePosterUrl = null,
                dateVue = 1700000000000L,
                note = 4.5f,
                critique = "Masterpiece",
                revisionnage = false,
                spoiler = false
            )
        )

        watchlistDao.watchlist.add(
            DbWatchlist(
                titleId = "tv_200",
                titleType = "SERIE",
                titleName = "Breaking Bad",
                titlePosterUrl = null,
                dateAdded = 1700000000000L
            )
        )

        val repo = Repository(
            logDao = logDao,
            watchlistDao = watchlistDao,
            customListDao = customListDao,
            seasonProgressDao = seasonProgressDao,
            collectionCacheDao = FakeCollectionCacheDao(),
            sagaSizeDao = FakeSagaSizeDao(),
            preferenceManager = PreferenceManager(testContext)
        )

        val json = repo.exportBackupJson()
        assertTrue(json.contains("Inception"))
        assertTrue(json.contains("Breaking Bad"))

        val targetLogDao = FakeLogDao()
        val targetWatchlistDao = FakeWatchlistDao()
        val targetRepo = Repository(
            logDao = targetLogDao,
            watchlistDao = targetWatchlistDao,
            customListDao = FakeCustomListDao(),
            seasonProgressDao = FakeSeasonProgressDao(),
            collectionCacheDao = FakeCollectionCacheDao(),
            sagaSizeDao = FakeSagaSizeDao(),
            preferenceManager = PreferenceManager(testContext)
        )

        val summary = targetRepo.importBackup(json)
        assertEquals(1, summary.logsCount)
        assertEquals(1, summary.watchlistCount)

        assertEquals("Inception", targetLogDao.logs[0].titleName)
        assertEquals("Breaking Bad", targetWatchlistDao.watchlist[0].titleName)
    }

    @Test
    fun testCsvExportAndImport() = runBlocking {
        val logDao = FakeLogDao()
        val watchlistDao = FakeWatchlistDao()

        logDao.logs.add(
            DbLogEntry(
                id = 1,
                titleId = "movie_100",
                titleType = "FILM",
                titleName = "Interstellar",
                titlePosterUrl = null,
                dateVue = 1700000000000L,
                note = 5.0f,
                critique = "Incroyable",
                revisionnage = true,
                spoiler = false
            )
        )

        val repo = Repository(
            logDao = logDao,
            watchlistDao = watchlistDao,
            customListDao = FakeCustomListDao(),
            seasonProgressDao = FakeSeasonProgressDao(),
            collectionCacheDao = FakeCollectionCacheDao(),
            sagaSizeDao = FakeSagaSizeDao(),
            preferenceManager = PreferenceManager(testContext)
        )

        val csv = repo.exportBackupCsv()
        println("GENERATED CSV:\n$csv")
        assertTrue("CSV should contain Interstellar. Output was: $csv", csv.contains("Interstellar"))
        assertTrue("CSV should contain LOGS section. Output was: $csv", csv.contains("LOGS"))

        val targetLogDao = FakeLogDao()
        val targetRepo = Repository(
            logDao = targetLogDao,
            watchlistDao = FakeWatchlistDao(),
            customListDao = FakeCustomListDao(),
            seasonProgressDao = FakeSeasonProgressDao(),
            collectionCacheDao = FakeCollectionCacheDao(),
            sagaSizeDao = FakeSagaSizeDao(),
            preferenceManager = PreferenceManager(testContext)
        )

        val summary = targetRepo.importBackup(csv)
        assertEquals(1, summary.logsCount)
        assertEquals("Interstellar", targetLogDao.logs[0].titleName)
    }

    @Test
    fun testCsvDateParsingAndPreservation() = runBlocking {
        val logDao = FakeLogDao()
        val watchlistDao = FakeWatchlistDao()

        // Test with both date string format and raw epoch timestamp
        val csvContent = """
            === LOGS DE VISIONNAGE ===
            ID,ID_Titre,Type,Titre,Date_Vue,Note,Critique,Revisionnage,Spoiler,Collection
            1,"movie_1","FILM","Inception","2023-11-15 12:00:00",4.5,"Great",false,false,"Nolan"
            2,"movie_2","FILM","Oppenheimer","1700000000000",5.0,"Masterpiece",false,false,"Nolan"

            === WATCHLIST ===
            ID_Titre,Type,Titre,Date_Ajout,Annee,Genres,Note_Moyenne,Collection
            "movie_3","FILM","Dunkirk","2023-11-16 14:30:00","2017","War,Drama",4.0,"Nolan"
        """.trimIndent()

        val repo = Repository(
            logDao = logDao,
            watchlistDao = watchlistDao,
            customListDao = FakeCustomListDao(),
            seasonProgressDao = FakeSeasonProgressDao(),
            collectionCacheDao = FakeCollectionCacheDao(),
            sagaSizeDao = FakeSagaSizeDao(),
            preferenceManager = PreferenceManager(testContext)
        )

        val summary = repo.importBackup(csvContent)
        assertEquals(2, summary.logsCount)
        assertEquals(1, summary.watchlistCount)

        assertEquals("Inception", logDao.logs[0].titleName)
        assertTrue("dateVue should be parsed from formatted date string", logDao.logs[0].dateVue > 0L)

        assertEquals("Oppenheimer", logDao.logs[1].titleName)
        assertEquals(1700000000000L, logDao.logs[1].dateVue)

        assertEquals("Dunkirk", watchlistDao.watchlist[0].titleName)
        assertTrue("dateAdded should be parsed from formatted date string", watchlistDao.watchlist[0].dateAdded > 0L)
    }

    @Test
    fun testTitleMetaCachePersistence() = runBlocking {
        val metaDao = FakeTitleMetaCacheDao()
        metaDao.upsert(DbTitleMetaCache(titleId = "movie_100", genres = "Action,Sci-Fi", studioOrDirector = "Christopher Nolan", voteAverage = 8.8f, runtime = 148))
        // Cache already at the current mapping version: nothing to invalidate (#141).
        PreferenceManager(testContext).updateTitleMetaVersion(Repository.TITLE_META_VERSION)

        val repo = Repository(
            logDao = FakeLogDao(),
            watchlistDao = FakeWatchlistDao(),
            customListDao = FakeCustomListDao(),
            seasonProgressDao = FakeSeasonProgressDao(),
            collectionCacheDao = FakeCollectionCacheDao(),
            sagaSizeDao = FakeSagaSizeDao(),
            titleMetaCacheDao = metaDao,
            preferenceManager = PreferenceManager(testContext)
        )

        repo.loadTitleMetaCacheFromDb()

        val logs = listOf(
            DbLogEntry(id = 1, titleId = "movie_100", titleType = "FILM", titleName = "Inception", titlePosterUrl = null, dateVue = 1700000000000L, note = 5.0f, critique = "", revisionnage = false, spoiler = false)
        )

        val stats = repo.getProfileStats(logs)
        assertEquals(1, stats.totalLogs)
        assertEquals(2, stats.topGenres.size)
        assertEquals("Action", stats.topGenres[0].first)
        assertEquals("Christopher Nolan", stats.topDirectorsOrStudios[0].first)
        assertEquals(148, stats.totalRuntimeMinutes)
    }


    private fun repoWith(logDao: FakeLogDao, watchlistDao: FakeWatchlistDao = FakeWatchlistDao(), customListDao: FakeCustomListDao = FakeCustomListDao()) = Repository(
        logDao = logDao,
        watchlistDao = watchlistDao,
        customListDao = customListDao,
        seasonProgressDao = FakeSeasonProgressDao(),
        collectionCacheDao = FakeCollectionCacheDao(),
        sagaSizeDao = FakeSagaSizeDao(),
        preferenceManager = PreferenceManager(testContext)
    )

    // #148: a Letterboxd diary.csv (8 columns, no "===" section) used to be imported as
    // logs with titleType = "Year"/"2019", crashing Home at every launch.
    @Test
    fun testLetterboxdCsvIsRejectedWithoutInsertingAnything() = runBlocking {
        val logDao = FakeLogDao()
        val csvContent = """
            Date,Name,Year,Letterboxd URI,Rating,Rewatch,Tags,Watched Date
            2024-01-02,Parasite,2019,https://boxd.it/abc,4.5,,,2024-01-01
            2024-01-05,Dune,2021,https://boxd.it/def,4,Yes,,2024-01-04
        """.trimIndent()

        val error = runCatching { repoWith(logDao).importBackup(csvContent) }.exceptionOrNull()

        assertTrue("Expected IllegalArgumentException, got $error", error is IllegalArgumentException)
        assertTrue(logDao.logs.isEmpty())
    }

    @Test
    fun testCsvImportSkipsRowsWithUnknownTitleType() = runBlocking {
        val logDao = FakeLogDao()
        val watchlistDao = FakeWatchlistDao()
        val csvContent = """
            === LOGS DE VISIONNAGE ===
            ID,ID_Titre,Type,Titre,Date_Vue,Note,Critique,Revisionnage,Spoiler,Collection
            1,"movie_1","FILM","Inception","2023-11-15 12:00:00",4.5,"",false,false,""
            2,"movie_2","2019","Parasite","2023-11-15 12:00:00",4.5,"",false,false,""
            3,"tv_3","serie","Dark","2023-11-15 12:00:00",4.0,"",false,false,""

            === WATCHLIST ===
            ID_Titre,Type,Titre,Date_Ajout,Annee,Genres,Note_Moyenne,Collection
            "movie_4","DOCUMENTARY","Free Solo","2023-11-16 14:30:00","2018","",4.0,""
        """.trimIndent()

        val summary = repoWith(logDao, watchlistDao).importBackup(csvContent)

        assertEquals(2, summary.logsCount)
        assertEquals(0, summary.watchlistCount)
        assertEquals(2, summary.skippedCount)
        assertEquals(listOf("FILM", "SERIE"), logDao.logs.map { it.titleType })
        assertTrue(watchlistDao.watchlist.isEmpty())
    }

    @Test
    fun testJsonImportSkipsEntriesWithUnknownTitleType() = runBlocking {
        val json = """
            {
              "version": 1,
              "exportedAt": 1700000000000,
              "logs": [
                {"id": 1, "titleId": "movie_1", "titleType": "FILM", "titleName": "Inception", "dateVue": 1700000000000, "note": 4.5, "critique": "", "revisionnage": false, "spoiler": false},
                {"id": 2, "titleId": "movie_2", "titleType": "2019", "titleName": "Parasite", "dateVue": 1700000000000, "note": 4.5, "critique": "", "revisionnage": false, "spoiler": false}
              ],
              "watchlist": [
                {"titleId": "anime_3", "titleType": "anime", "titleName": "Frieren", "dateAdded": 1700000000000}
              ],
              "customListTitles": [
                {"id": 1, "listId": 1, "titleId": "x", "titleType": "Year", "titleName": "X", "orderIndex": 0}
              ]
            }
        """.trimIndent()
        val logDao = FakeLogDao()
        val watchlistDao = FakeWatchlistDao()
        val customListDao = FakeCustomListDao()

        val summary = repoWith(logDao, watchlistDao, customListDao).importBackup(json)

        assertEquals(1, summary.logsCount)
        assertEquals(1, summary.watchlistCount)
        assertEquals(2, summary.skippedCount)
        assertEquals("Inception", logDao.logs.single().titleName)
        assertEquals("ANIME", watchlistDao.watchlist.single().titleType)
        assertTrue(customListDao.titles.isEmpty())
    }

}
