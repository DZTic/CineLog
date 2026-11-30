package com.example.data.repository

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppDatabase
import com.example.data.CustomListDao
import com.example.data.DbCustomList
import com.example.data.DbCustomListTitle
import com.example.data.DbLogEntry
import com.example.data.DbWatchlist
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RepositoriesTest {

    private lateinit var database: AppDatabase
    private lateinit var logRepository: LogRepository
    private lateinit var watchlistRepository: WatchlistRepository
    private lateinit var customListRepository: CustomListRepository
    private lateinit var backupRepository: BackupRepository

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        logRepository = LogRepository(database.logDao())
        watchlistRepository = WatchlistRepository(database.watchlistDao())
        customListRepository = CustomListRepository(database.customListDao())
        backupRepository = BackupRepository(
            database.logDao(),
            database.watchlistDao(),
            database.customListDao(),
            database.seasonProgressDao()
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun testLogRepositoryOperations() = runBlocking {
        val entry = DbLogEntry(
            id = 1,
            titleId = "movie_1",
            titleType = "FILM",
            titleName = "Inception",
            titlePosterUrl = null,
            dateVue = System.currentTimeMillis(),
            note = 4.5f,
            critique = "Chef d'oeuvre",
            revisionnage = false,
            spoiler = false
        )

        logRepository.saveLogEntry(entry)
        val logs = logRepository.getLogsStream().first()
        assertEquals(1, logs.size)
        assertEquals("Inception", logs[0].titleName)

        val watchedIds = logRepository.getWatchedTitleIds()
        assertTrue(watchedIds.contains("movie_1"))

        val logsForTitle = logRepository.getLogsForTitle("movie_1").first()
        assertEquals(1, logsForTitle.size)

        logRepository.deleteLogById(1)
        val logsAfterDelete = logRepository.getLogsStream().first()
        assertTrue(logsAfterDelete.isEmpty())
        assertFalse(logRepository.getWatchedTitleIds().contains("movie_1"))
    }

    @Test
    fun testWatchlistRepositoryOperations() = runBlocking {
        val item = DbWatchlist(
            titleId = "movie_2",
            titleType = "FILM",
            titleName = "Interstellar",
            titlePosterUrl = null
        )

        assertFalse(watchlistRepository.isInWatchlistStream("movie_2").first())
        watchlistRepository.addToWatchlist(item)
        assertTrue(watchlistRepository.isInWatchlistStream("movie_2").first())

        val list = watchlistRepository.getWatchlistStream().first()
        assertEquals(1, list.size)

        watchlistRepository.removeFromWatchlist("movie_2")
        assertFalse(watchlistRepository.isInWatchlistStream("movie_2").first())
    }

    @Test
    fun testWatchlistRepositoryBatchInsertMissing() = runBlocking {
        val item1 = DbWatchlist(
            titleId = "movie_1",
            titleType = "FILM",
            titleName = "Title 1",
            titlePosterUrl = null
        )
        val item2 = DbWatchlist(
            titleId = "movie_2",
            titleType = "FILM",
            titleName = "Title 2",
            titlePosterUrl = null
        )
        val item3 = DbWatchlist(
            titleId = "movie_3",
            titleType = "FILM",
            titleName = "Title 3",
            titlePosterUrl = null
        )

        watchlistRepository.addToWatchlist(item1)
        assertEquals(1, watchlistRepository.getWatchlistStream().first().size)

        // Tente d'insérer item1, item2, item3 en lot (item1 déjà présent)
        watchlistRepository.insertMissingWatchlists(listOf(item1, item2, item3))

        val allItems = watchlistRepository.getWatchlistStream().first()
        assertEquals(3, allItems.size)
        val ids = allItems.map { it.titleId }.toSet()
        assertTrue(ids.contains("movie_1"))
        assertTrue(ids.contains("movie_2"))
        assertTrue(ids.contains("movie_3"))
    }

    @Test
    fun testCustomListRepositoryOperations() = runBlocking {
        val listId = customListRepository.createCustomList("SF Favorites", "Best Sci-Fi")
        val lists = customListRepository.getCustomListsStream().first()
        assertEquals(1, lists.size)
        assertEquals("SF Favorites", lists[0].name)

        customListRepository.addTitleToList(listId.toInt(), "movie_1", "FILM", "Inception", null)
        val titles = customListRepository.getTitlesForListStream(listId.toInt()).first()
        assertEquals(1, titles.size)
        assertEquals("Inception", titles[0].titleName)

        customListRepository.deleteCustomList(listId.toInt())
        val listsAfterDelete = customListRepository.getCustomListsStream().first()
        assertTrue(listsAfterDelete.isEmpty())
    }

    @Test
    fun testCustomListRepositoryReorderTitles() = runBlocking {
        val listId = customListRepository.createCustomList("Top Films", "Classement").toInt()
        customListRepository.addTitleToList(listId, "m1", "FILM", "Film 1", null)
        customListRepository.addTitleToList(listId, "m2", "FILM", "Film 2", null)
        customListRepository.addTitleToList(listId, "m3", "FILM", "Film 3", null)

        val initialTitles = customListRepository.getTitlesForListStream(listId).first()
        assertEquals("Film 1", initialTitles[0].titleName)
        assertEquals("Film 2", initialTitles[1].titleName)
        assertEquals("Film 3", initialTitles[2].titleName)

        // Réordonne : Film 3 en 1er (index 0), Film 2 (index 1), Film 1 (index 2)
        val reversed = listOf(initialTitles[2], initialTitles[1], initialTitles[0])
        customListRepository.reorderCustomListTitles(reversed)

        val reorderedTitles = customListRepository.getTitlesForListStream(listId).first()
        assertEquals("Film 3", reorderedTitles[0].titleName)
        assertEquals(0, reorderedTitles[0].orderIndex)
        assertEquals("Film 2", reorderedTitles[1].titleName)
        assertEquals(1, reorderedTitles[1].orderIndex)
        assertEquals("Film 1", reorderedTitles[2].titleName)
        assertEquals(2, reorderedTitles[2].orderIndex)
    }

    @Test
    fun testBackupRepositoryJsonExportAndImport() = runBlocking {
        val entry = DbLogEntry(
            id = 10,
            titleId = "movie_10",
            titleType = "FILM",
            titleName = "Oppenheimer",
            titlePosterUrl = null,
            dateVue = System.currentTimeMillis(),
            note = 5.0f,
            critique = "Masterpiece",
            revisionnage = false,
            spoiler = false
        )
        logRepository.saveLogEntry(entry)

        val json = backupRepository.exportBackupJson()
        assertTrue(json.contains("Oppenheimer"))

        logRepository.deleteLogById(10)
        assertTrue(logRepository.getLogsStream().first().isEmpty())

        val summary = backupRepository.importBackup(json)
        assertEquals(1, summary.logsCount)
        assertEquals(1, logRepository.getLogsStream().first().size)
    }

    // --- #142: import must merge, never overwrite local rows, and be atomic ---

    private fun log(id: Int, titleId: String, name: String, date: Long) = DbLogEntry(
        id = id, titleId = titleId, titleType = "FILM", titleName = name, titlePosterUrl = null,
        dateVue = date, note = 4f, critique = "", revisionnage = false, spoiler = false
    )

    private fun transactionalBackup(customListDao: CustomListDao = database.customListDao()) = BackupRepository(
        database.logDao(),
        database.watchlistDao(),
        customListDao,
        database.seasonProgressDao(),
        transactionRunner = { block -> database.withTransaction { block() } }
    )

    /** Backup exported by "device A": logs 1..2, list 1 holding one title. */
    private val deviceABackup = """
        {
          "version": 1, "exportedAt": 1700000000000,
          "logs": [
            {"id": 1, "titleId": "movie_a1", "titleType": "FILM", "titleName": "A1", "dateVue": 1000, "note": 4.0, "critique": "", "revisionnage": false, "spoiler": false},
            {"id": 2, "titleId": "movie_a2", "titleType": "FILM", "titleName": "A2", "dateVue": 2000, "note": 4.0, "critique": "", "revisionnage": false, "spoiler": false}
          ],
          "watchlist": [
            {"titleId": "movie_w", "titleType": "FILM", "titleName": "From backup", "dateAdded": 5000}
          ],
          "customLists": [
            {"id": 1, "name": "Liste de A", "description": "", "dateCreated": 1111}
          ],
          "customListTitles": [
            {"id": 1, "listId": 1, "titleId": "movie_la", "titleType": "FILM", "titleName": "LA", "orderIndex": 0}
          ]
        }
    """.trimIndent()

    @Test
    fun importKeepsLocalRowsThatShareBackupIds() = runBlocking {
        val logDao = database.logDao()
        val listDao = database.customListDao()
        logDao.insertLogs(listOf(log(1, "movie_b1", "B1", 10), log(2, "movie_b2", "B2", 20)))
        val localListId = listDao.insertCustomList(DbCustomList(id = 1, name = "Liste de B", description = "", dateCreated = 2222)).toInt()
        listDao.insertCustomListTitle(DbCustomListTitle(listId = localListId, titleId = "movie_lb", titleType = "FILM", titleName = "LB", titlePosterUrl = null, orderIndex = 0))
        database.watchlistDao().insertWatchlist(DbWatchlist(titleId = "movie_w", titleType = "FILM", titleName = "Local", titlePosterUrl = null, dateAdded = 9000))

        val summary = transactionalBackup().importBackup(deviceABackup)

        assertEquals(setOf("A1", "A2", "B1", "B2"), logDao.getAllLogsList().map { it.titleName }.toSet())
        assertEquals(2, summary.logsCount)
        assertEquals(1, summary.customListsCount)
        // The local list keeps only its own title; the backup's title lands in the new list.
        assertEquals(listOf("movie_lb"), listDao.getCustomListTitles(localListId).first().map { it.titleId })
        val imported = listDao.getAllCustomListsList().single { it.name == "Liste de A" }
        assertTrue(imported.id != localListId)
        assertEquals(listOf("movie_la"), listDao.getCustomListTitles(imported.id).first().map { it.titleId })
        // Local watchlist entry wins over the backup's copy.
        assertEquals("Local", database.watchlistDao().getAllWatchlistList().single().titleName)
        assertEquals(1, summary.duplicateCount)
    }

    @Test
    fun importingTheSameBackupTwiceAddsNothing() = runBlocking {
        val repo = transactionalBackup()
        repo.importBackup(deviceABackup)

        val second = repo.importBackup(deviceABackup)

        assertEquals(0, second.logsCount)
        assertEquals(0, second.watchlistCount)
        assertEquals(0, second.customListsCount)
        assertEquals(2 + 1 + 1 + 1, second.duplicateCount)
        assertEquals(2, database.logDao().getAllLogsList().size)
        assertEquals(1, database.customListDao().getAllCustomListsList().size)
        assertEquals(1, database.customListDao().getAllCustomListTitlesList().size)
    }

    @Test
    fun csvImportIgnoresTheIdColumn() = runBlocking {
        database.logDao().insertLog(log(1, "movie_local", "Local", 10))
        val csv = """
            === LOGS DE VISIONNAGE ===
            ID,ID_Titre,Type,Titre,Date_Vue,Note,Critique,Revisionnage,Spoiler,Collection
            1,"movie_csv","FILM","Csv","1700000000000",4.0,"",false,false,""
        """.trimIndent()

        val summary = transactionalBackup().importBackup(csv)

        assertEquals(1, summary.logsCount)
        assertEquals(setOf("Local", "Csv"), database.logDao().getAllLogsList().map { it.titleName }.toSet())
    }

    @Test
    fun failedImportLeavesTheDatabaseUntouched() = runBlocking {
        database.logDao().insertLog(log(1, "movie_local", "Local", 10))
        val failingListDao = object : CustomListDao by database.customListDao() {
            override suspend fun insertCustomListTitles(titles: List<DbCustomListTitle>) {
                throw IllegalStateException("disk full")
            }
        }

        val error = runCatching { transactionalBackup(failingListDao).importBackup(deviceABackup) }.exceptionOrNull()

        assertTrue(error is IllegalStateException)
        assertEquals(listOf("Local"), database.logDao().getAllLogsList().map { it.titleName })
        assertTrue(database.watchlistDao().getAllWatchlistList().isEmpty())
        assertTrue(database.customListDao().getAllCustomListsList().isEmpty())
    }
}
