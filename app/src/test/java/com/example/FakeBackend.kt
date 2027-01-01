package com.example

import android.content.Context
import android.os.Looper
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppDatabase
import com.example.data.CustomListDao
import com.example.data.JikanApiService
import com.example.data.LogDao
import com.example.data.PreferenceManager
import com.example.data.Repository
import com.example.data.TmdbApiService
import com.example.data.WatchlistDao
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.job
import org.robolectric.Shadows.shadowOf
import java.io.IOException
import java.lang.reflect.Proxy
import java.util.concurrent.CopyOnWriteArrayList

/**
 * A real [Repository] on an in-memory database, whose network calls go to [answer] (method name,
 * arguments) and are listed in [requests]. By default every call fails, as when offline.
 */
class FakeBackend(
    wrapLogDao: (LogDao) -> LogDao = { it },
    wrapWatchlistDao: (WatchlistDao) -> WatchlistDao = { it },
    wrapCustomListDao: (CustomListDao) -> CustomListDao = { it },
    private val answer: (String, Array<Any?>) -> Any = { _, _ -> throw IOException("offline") }
) {
    private val context: Context = ApplicationProvider.getApplicationContext()
    val requests = CopyOnWriteArrayList<String>()
    val preferenceManager = PreferenceManager(context)
    val database: AppDatabase = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
        .allowMainThreadQueries()
        .build()

    val repository = Repository(
        logDao = wrapLogDao(database.logDao()),
        watchlistDao = wrapWatchlistDao(database.watchlistDao()),
        customListDao = wrapCustomListDao(database.customListDao()),
        seasonProgressDao = database.seasonProgressDao(),
        collectionCacheDao = database.collectionCacheDao(),
        sagaSizeDao = database.sagaSizeDao(),
        titleMetaCacheDao = database.titleMetaCacheDao(),
        preferenceManager = preferenceManager,
        context = context,
        applicationScope = CoroutineScope(Job().apply { cancel() }),
        tmdbApiOverride = fake(TmdbApiService::class.java),
        jikanApiOverride = fake(JikanApiService::class.java)
    )

    @Suppress("UNCHECKED_CAST")
    private fun <T> fake(type: Class<T>): T =
        Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, args ->
            requests += method.name
            answer(method.name, args)
        } as T

    fun count(request: String) = requests.count { it == request }

    /** Stops [viewModels] first: a query still running on a closed database fails another test. */
    fun close(vararg viewModels: ViewModel) {
        val jobs = viewModels.map { it.viewModelScope.coroutineContext.job.apply { cancel() } }
        val deadline = System.currentTimeMillis() + 5_000
        while (jobs.any { !it.isCompleted } && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
        database.close()
    }
}
