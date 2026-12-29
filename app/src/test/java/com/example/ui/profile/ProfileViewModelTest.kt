package com.example.ui.profile

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.R
import com.example.data.AppDatabase
import com.example.data.DbLogEntry
import com.example.data.DbTitleMetaCache
import com.example.data.PreferenceManager
import com.example.data.Repository
import com.example.data.TitleMetaCacheDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** #179: a database failure while loading or refreshing the Profile used to crash the app. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ProfileViewModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var database: AppDatabase
    private var cacheIsBroken = true

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(),
            AppDatabase::class.java
        )
            .allowMainThreadQueries()
            .setQueryExecutor { it.run() }
            .setTransactionExecutor { it.run() }
            .build()
    }

    @After
    fun tearDown() {
        database.close()
        Dispatchers.resetMain()
    }

    private fun createViewModel(): ProfileViewModel {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dao = database.titleMetaCacheDao()
        val flakyDao = object : TitleMetaCacheDao by dao {
            override suspend fun getAllList(): List<DbTitleMetaCache> {
                check(!cacheIsBroken) { "database is corrupted" }
                return dao.getAllList()
            }

            override suspend fun getByTitleIds(titleIds: List<String>): List<DbTitleMetaCache> {
                check(!cacheIsBroken) { "too many SQL variables" }
                return dao.getByTitleIds(titleIds)
            }
        }
        return ProfileViewModel(
            Repository(
                logDao = database.logDao(),
                watchlistDao = database.watchlistDao(),
                customListDao = database.customListDao(),
                seasonProgressDao = database.seasonProgressDao(),
                collectionCacheDao = database.collectionCacheDao(),
                sagaSizeDao = database.sagaSizeDao(),
                titleMetaCacheDao = flakyDao,
                preferenceManager = PreferenceManager(context),
                context = context
            )
        )
    }

    @Test
    fun failedRefresh_reportsAnErrorThenRecovers() = runTest(testDispatcher) {
        // Cached metadata: a working refresh needs no network call.
        database.titleMetaCacheDao().upsert(
            DbTitleMetaCache("offline_1", "Drame", null, 7f, 120, System.currentTimeMillis())
        )
        database.logDao().insertLog(
            DbLogEntry(
                titleId = "offline_1",
                titleType = "FILM",
                titleName = "Titre",
                titlePosterUrl = null,
                dateVue = System.currentTimeMillis(),
                note = 4f,
                critique = "",
                revisionnage = false,
                spoiler = false
            )
        )
        // The failing init block already runs here: runTest fails on any uncaught exception.
        val viewModel = createViewModel()
        backgroundScope.launch { viewModel.allLogs.collect {} }
        viewModel.allLogs.first { !it.isNullOrEmpty() }

        viewModel.refreshProfile()

        assertEquals(R.string.error_generic, viewModel.profileError.filterNotNull().first())
        assertEquals(false, viewModel.profileRefreshing.first { !it })

        cacheIsBroken = false
        viewModel.refreshProfile()
        viewModel.profileRefreshing.first { !it }
        assertNull(viewModel.profileError.value)
    }
}
