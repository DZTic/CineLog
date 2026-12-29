package com.example.data

import android.content.Context
import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.paging.PagingSource
import androidx.paging.PagingState
import com.example.R
import com.example.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Cache
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.io.File
import java.util.concurrent.TimeUnit
import com.example.util.DateFormatter
import java.util.Calendar
import java.util.concurrent.ConcurrentHashMap

enum class TitleType {
    FILM, SERIE, ANIME;

    val displayNameRes: Int
        get() = when (this) {
            FILM -> R.string.title_type_film
            SERIE -> R.string.title_type_serie
            ANIME -> R.string.title_type_anime
        }

    val displayName: String
        get() = when (this) {
            FILM -> "Film"
            SERIE -> "Série"
            ANIME -> "Anime"
        }

    companion object {
        /**
         * Converts a `titleType` read from the database (or an import file)
         * without ever throwing: unknown or legacy values fall back to [FILM]
         * so a single bad row cannot crash a screen during composition (#148).
         */
        fun fromDb(raw: String?): TitleType = parseOrNull(raw) ?: FILM

        /** Strict, case-insensitive parse; `null` when [raw] is not a known type. */
        fun parseOrNull(raw: String?): TitleType? {
            val value = raw?.trim().orEmpty()
            return entries.firstOrNull { it.name.equals(value, ignoreCase = true) }
        }
    }
}

@Immutable
data class CineSeason(
    val seasonNumber: Int,
    val name: String,
    val episodeCount: Int
)

enum class SeasonStatus {
    NOT_WATCHED, WATCHING, WATCHED;

    val displayNameRes: Int
        get() = when (this) {
            NOT_WATCHED -> R.string.season_status_not_watched
            WATCHING -> R.string.season_status_watching
            WATCHED -> R.string.season_status_watched
        }

    val displayName: String
        get() = when (this) {
            NOT_WATCHED -> "Non vue"
            WATCHING -> "En cours"
            WATCHED -> "Vue"
        }
}

@Immutable
data class ProfileStats(
    val totalLogs: Int = 0,
    val averageScore: Float = 0f,
    val rewatchCount: Int = 0,
    val currentStreak: Int = 0,
    val maxStreak: Int = 0,
    val mostProductiveYear: Pair<String, Int>? = null,
    /** Last 12 calendar months, oldest first: score chart, and activity chart (last 6, #164). */
    val monthlySeries: List<MonthPoint> = emptyList(),
    val topGenres: List<Pair<String, Int>> = emptyList(),
    val topDirectorsOrStudios: List<Pair<String, Int>> = emptyList(),
    val communityScoreDelta: Float? = null,
    val totalRuntimeMinutes: Int = 0,
    /** Distinct logged titles whose metadata (genres, runtime…) is known (#154). */
    val titlesWithMetadata: Int = 0,
    /** Distinct logged titles; metadata-based stats cover [titlesWithMetadata] of them. */
    val distinctTitles: Int = 0
)

// Informations enrichies recuperées depuis la fiche détaillée d'un titre
// (utilisées par les statistiques du profil, issue #29).
private data class TitleMeta(
    val genres: List<String>,
    val studioOrDirector: String?,
    val voteAverage: Float,
    val runtime: Int?
)

@Immutable
data class CineTitle(
    val id: String,          // e.g., "movie_123", "tv_456", "anime_789"
    val type: TitleType,     // FILM, SERIE, ANIME
    val title: String,
    val year: String,
    val posterUrl: String?,
    val synopsis: String,
    val genres: List<String>,
    val voteAverage: Float,
    val studioOrDirector: String? = null,
    val seasons: List<CineSeason> = emptyList(),
    val collectionId: Int? = null,   // TMDB "saga" this movie belongs to, if any
    val collectionName: String? = null,
    val collectionPosterUrl: String? = null, // official saga poster, distinct from this movie's own poster
    val runtime: Int? = null,
    /** First billed actors, shown on the detail screen (kept apart from the director, #141). */
    val cast: List<String> = emptyList()
)

/** One network source of titles, tried in order by [firstAvailableTitles]. */
class TitleSource(val name: String, val fetch: suspend () -> List<CineTitle>)

/**
 * Tries [sources] in order and returns the first non-empty result. An empty list means at
 * least one source answered "no results" (real end of list); if every source threw, the last
 * error is rethrown instead of being disguised as an empty page (#155).
 */
internal suspend fun firstAvailableTitles(tag: String, vararg sources: TitleSource): List<CineTitle> {
    var lastError: Exception? = null
    var anySucceeded = false
    for (source in sources) {
        try {
            val items = source.fetch()
            anySucceeded = true
            if (items.isNotEmpty()) return items
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.e(tag, "${source.name} failed: ${e.localizedMessage}")
            lastError = e
        }
    }
    if (!anySucceeded && lastError != null) throw lastError
    return emptyList()
}

class SearchPagingSource(
    private val repository: Repository,
    private val query: String,
    private val typeFilter: TitleType?
) : PagingSource<Int, CineTitle>() {
    // Lists are append-only (no prevKey): a refresh restarts from the first page so that the
    // titles above the anchor stay reachable (#153).
    override fun getRefreshKey(state: PagingState<Int, CineTitle>): Int? = null

    /** Ids already emitted by this source: pages overlap when rankings shift (#153). */
    private val emittedIds: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, CineTitle> {
        val page = params.key ?: 1
        return try {
            val items = repository.searchTitlesPaged(query, typeFilter, page)
            LoadResult.Page(
                data = items.filter { emittedIds.add(it.id) },
                // Append only: a refresh starts a new source, so there is nothing to prepend.
                prevKey = null,
                nextKey = if (items.isEmpty() || page >= 500) null else page + 1
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            LoadResult.Error(e)
        }
    }
}

class DiscoverPagingSource(
    private val fetchPage: suspend (page: Int) -> List<CineTitle>,
    private val watchedTitleIds: suspend () -> Set<String>
) : PagingSource<Int, CineTitle>() {
    /**
     * Ids already emitted by this source. Deduplicating only inside one load() let the same
     * title appear on two pages (TMDB popularity shifts between calls, Jikan paging), and two
     * grid items with the same key crash LazyVerticalGrid (#153).
     */
    private val emittedIds: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    constructor(repository: Repository, typeFilter: TitleType) : this(
        // Network only: a failure must not look like the end of the list (#155).
        fetchPage = { page -> repository.fetchTrendingOrPopularPage(typeFilter, page) },
        watchedTitleIds = { repository.getWatchedTitleIds() }
    )

    // Lists are append-only (no prevKey): a refresh restarts from the first page so that the
    // titles above the anchor stay reachable (#153).
    override fun getRefreshKey(state: PagingState<Int, CineTitle>): Int? = null

    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, CineTitle> {
        val startPage = params.key ?: 1
        return try {
            val watchedIds = watchedTitleIds()
            val accumulated = mutableListOf<CineTitle>()
            var currentPage = startPage
            val maxPagesToFetch = 5
            var pagesFetched = 0
            val targetSize = params.loadSize.coerceAtLeast(15)
            var lastPageHadItems = true

            while (accumulated.size < targetSize && currentPage <= 500 && pagesFetched < maxPagesToFetch) {
                val items = try {
                    fetchPage(currentPage)
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    // Nothing to show yet: let Paging expose a retryable error. Otherwise keep
                    // what we have and retry the failed page on the next append.
                    if (accumulated.isEmpty()) return LoadResult.Error(e)
                    break
                }
                pagesFetched++
                currentPage++

                if (items.isEmpty()) {
                    lastPageHadItems = false
                    break
                }

                for (item in items) {
                    if (item.id !in watchedIds && emittedIds.add(item.id)) {
                        accumulated.add(item)
                    }
                }
            }

            LoadResult.Page(
                data = accumulated,
                // Append only: one load spans several API pages, so "startPage - 1" pointed
                // into pages already shown; a refresh starts a new source anyway.
                prevKey = null,
                nextKey = if (!lastPageHadItems || currentPage > 500) null else currentPage
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            LoadResult.Error(e)
        }
    }
}

class Repository(
    private val logDao: LogDao,
    private val watchlistDao: WatchlistDao,
    private val customListDao: CustomListDao,
    private val seasonProgressDao: SeasonProgressDao,
    private val collectionCacheDao: CollectionCacheDao,
    private val sagaSizeDao: SagaSizeDao,
    private val titleMetaCacheDao: TitleMetaCacheDao? = null,
    private val preferenceManager: PreferenceManager,
    private val context: Context? = null,
    private val moshi: com.squareup.moshi.Moshi = com.squareup.moshi.Moshi.Builder().build(),
    private val backupTransactionRunner: com.example.data.repository.TransactionRunner = { block -> block() },
    /** Outlives every screen: background work that must not die with a ViewModel (#163). */
    private val applicationScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    /** Replaces the network client in tests. */
    private val tmdbApiOverride: TmdbApiService? = null,
    private val jikanApiOverride: JikanApiService? = null
) {
    val logRepository = com.example.data.repository.LogRepository(logDao)
    val watchlistRepository = com.example.data.repository.WatchlistRepository(watchlistDao)
    val customListRepository = com.example.data.repository.CustomListRepository(customListDao)
    val backupRepository = com.example.data.repository.BackupRepository(
        logDao, watchlistDao, customListDao, seasonProgressDao, moshi = moshi,
        transactionRunner = backupTransactionRunner
    )

    companion object {
        const val CACHE_TTL_MS = 14 * 24 * 60 * 60 * 1000L // 14 jours
        /**
         * Stale title metadata refreshed per [enrichLogMetadata] call. Stale entries keep
         * being used meanwhile (stale-while-revalidate), so this only spreads the network load.
         */
        const val STALE_META_REFRESH_BATCH = 30
        /** Bump when the content mapped into title_meta_cache changes (2: real directors, #141). */
        const val TITLE_META_VERSION = 2
        /** Bump when cached saga sizes must be computed again (1: they missed one film, #165). */
        const val SAGA_SIZE_VERSION = 1
        /** SQLite bind-variable limit on older Android versions (IN (...) queries). */
        private const val SQLITE_MAX_VARIABLES = 900
        const val FAILED_RETRY_COOLDOWN_MS = 5 * 60 * 1000L // 5 minutes
        /** Jikan allows 3 requests/s and 60/min: stay just under both (#162). */
        internal val JIKAN_RATE_WINDOWS = listOf(
            SlidingWindowRateLimiter.Window(maxRequests = 3, durationMs = 1_100L),
            SlidingWindowRateLimiter.Window(maxRequests = 55, durationMs = 60_000L)
        )
        /** The proxy allows 60 requests/min per IP: enrichment keeps room for browsing (#162). */
        internal val PROXY_ENRICH_RATE_WINDOWS = listOf(
            SlidingWindowRateLimiter.Window(maxRequests = 40, durationMs = 60_000L)
        )
        private const val JIKAN_FAILURE_COOLDOWN_MS = 60_000L
        private const val DISCOVER_PAGES_PER_BATCH = 3
        private const val WATCHLIST_BACKFILL_BATCH = 20
        /** Stored when the service knows no release year for a title. */
        const val UNKNOWN_YEAR = "N/A"
    }

    private val failedFetchCache = ConcurrentHashMap<String, Long>()
    private val jikanRateLimiter = SlidingWindowRateLimiter(JIKAN_RATE_WINDOWS)
    private val proxyEnrichRateLimiter = SlidingWindowRateLimiter(PROXY_ENRICH_RATE_WINDOWS)
    @Volatile private var jikanTopAnimeSkipUntil = 0L

    private suspend fun <T> withJikanRateLimit(block: suspend () -> T): T {
        jikanRateLimiter.acquire()
        return block()
    }

    private val tag = "Repository"

    private val okHttpClient: OkHttpClient by lazy {
        val builder = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
        builder.addInterceptor { chain ->
            val request = chain.request().newBuilder()
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36 CineLog/1.0")
                .build()
            chain.proceed(request)
        }

        context?.cacheDir?.let { cacheDir ->
            builder.cache(Cache(File(cacheDir, "http_cache"), 10L * 1024 * 1024))
        }

        if (BuildConfig.DEBUG) {
            val logging = HttpLoggingInterceptor().apply {
                level = HttpLoggingInterceptor.Level.BODY
                // Never let the TMDB v4 access token leak into logcat.
                redactHeader("Authorization")
                redactHeader("Cookie")
            }
            builder.addInterceptor(logging)
        }

        builder.addNetworkInterceptor { chain ->
            val request = chain.request()
            val response = chain.proceed(request)
            val path = request.url.encodedPath
            val maxAge = when {
                path.contains("trending") || path.contains("discover") || path.contains("top/anime") -> 3600
                path.contains("search") || path.endsWith("/anime") -> 300
                path.contains("movie/") || path.contains("tv/") || path.contains("collection/") || path.contains("/full") -> 86400
                else -> 300
            }
            response.newBuilder()
                .header("Cache-Control", "public, max-age=$maxAge")
                .build()
        }

        builder.build()
    }

    private val jikanOkHttpClient: OkHttpClient by lazy {
        okHttpClient.newBuilder()
            .addInterceptor(JikanRateLimitInterceptor())
            .build()
    }

    private val jikanApi: JikanApiService by lazy {
        jikanApiOverride ?: Retrofit.Builder()
            .baseUrl("https://api.jikan.moe/v4/")
            .client(jikanOkHttpClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(JikanApiService::class.java)
    }

    private fun buildTmdbApi(baseUrl: String, bearerTokenProvider: (() -> String)? = null): TmdbApiService {
        val client = if (bearerTokenProvider != null) {
            okHttpClient.newBuilder()
                .addInterceptor { chain ->
                    val token = bearerTokenProvider()
                    val request = if (token.isEmpty()) {
                        chain.request()
                    } else {
                        chain.request().newBuilder()
                            .header("Authorization", "Bearer $token")
                            .build()
                    }
                    chain.proceed(request)
                }
                .build()
        } else {
            okHttpClient
        }
        return Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(client)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(TmdbApiService::class.java)
    }

    private val tmdbDirectApi: TmdbApiService by lazy {
        buildTmdbApi("https://api.themoviedb.org/3/") { getTmdbKey() }
    }

    private val tmdbProxyApi: TmdbApiService by lazy {
        buildTmdbApi(BuildConfig.TMDB_PROXY_BASE_URL.ifBlank { "https://api.themoviedb.org/3/" })
    }

    private val tmdbApi: TmdbApiService
        get() = tmdbApiOverride ?: if (getTmdbKey().isEmpty()) tmdbProxyApi else tmdbDirectApi

    // ==========================================
    // LOCAL ROOM DATABASE QUERY FLOWS
    // ==========================================

    val allLogs: Flow<List<DbLogEntry>> = logDao.getAllLogs()

    fun getLogsForTitle(titleId: String): Flow<List<DbLogEntry>> = logDao.getLogsForTitle(titleId)

    /**
     * Saves a log and takes the title off the watchlist in one transaction that leaving the
     * screen cannot interrupt, then fetches the title's metadata in [applicationScope]: the
     * caller no longer waits on TMDB/Jikan (#163). Errors of the local write are rethrown.
     */
    suspend fun logViewing(entry: DbLogEntry) {
        withContext(Dispatchers.IO + NonCancellable) {
            backupTransactionRunner {
                logDao.insertLog(entry)
                watchlistDao.deleteFromWatchlist(entry.titleId)
            }
        }
        if (!titleMetaCache.containsKey(entry.titleId)) {
            applicationScope.launch {
                try {
                    enrichLogMetadata(listOf(entry))
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Log.w(tag, "Background enrichLogMetadata failed for ${entry.titleId}: ${e.localizedMessage}")
                }
            }
        }
    }

    suspend fun deleteLogById(id: Int) = withContext(Dispatchers.IO) {
        logDao.deleteLogById(id)
    }

    val allWatchlist: Flow<List<DbWatchlist>> = watchlistDao.getAllWatchlist()

    fun isInWatchlist(titleId: String): Flow<Boolean> = watchlistDao.isInWatchlist(titleId)

    suspend fun addToWatchlist(item: DbWatchlist) = withContext(Dispatchers.IO) {
        watchlistDao.insertWatchlist(item)
    }

    suspend fun addToWatchlist(title: CineTitle) = withContext(Dispatchers.IO) {
        watchlistDao.insertWatchlist(
            DbWatchlist(
                titleId = title.id,
                titleType = title.type.name,
                titleName = title.title,
                titlePosterUrl = title.posterUrl,
                titleYear = title.year.ifBlank { null },
                titleGenres = title.genres.takeIf { it.isNotEmpty() }?.joinToString(","),
                titleVoteAverage = title.voteAverage.takeIf { it > 0f },
                collectionId = title.collectionId,
                collectionName = title.collectionName,
                collectionPosterUrl = title.collectionPosterUrl
            )
        )
    }

    /** Adds the titles that are neither watched nor already in the watchlist (#166). */
    suspend fun addAllToWatchlist(titles: List<CineTitle>) = withContext(Dispatchers.IO) {
        if (titles.isEmpty()) return@withContext
        val watchedIds = getWatchedTitleIds()
        val items = titles.filterNot { it.id in watchedIds }.map { title ->
            DbWatchlist(
                titleId = title.id,
                titleType = title.type.name,
                titleName = title.title,
                titlePosterUrl = title.posterUrl,
                titleYear = title.year.ifBlank { null },
                titleGenres = title.genres.takeIf { it.isNotEmpty() }?.joinToString(","),
                titleVoteAverage = title.voteAverage.takeIf { it > 0f },
                collectionId = title.collectionId,
                collectionName = title.collectionName,
                collectionPosterUrl = title.collectionPosterUrl
            )
        }
        watchlistDao.insertMissingWatchlists(items)
    }
    suspend fun removeFromWatchlist(titleId: String) = withContext(Dispatchers.IO) {
        watchlistDao.deleteFromWatchlist(titleId)
    }

    /**
     * Fetches the year, genres and rating of watchlist entries saved without them. Results are
     * written in batches: one write per title recomposed the whole grid each time (#186).
     * Returns the ids that could not be loaded.
     */
    suspend fun backfillWatchlistMetadata(titleIds: List<String>): Set<String> = coroutineScope {
        val failed = ConcurrentHashMap.newKeySet<String>()
        // Separate queues: Jikan's slower quota must not hold back movies and series.
        titleIds.partition { it.startsWith("anime_") }.toList().map { queue ->
            async(Dispatchers.IO) {
                queue.chunked(WATCHLIST_BACKFILL_BATCH).forEach { backfillWatchlistBatch(it, failed) }
            }
        }.awaitAll()
        failed
    }

    private suspend fun backfillWatchlistBatch(titleIds: List<String>, failed: MutableSet<String>) {
        val loaded = ConcurrentHashMap<String, WatchlistMetadata>()
        val semaphore = Semaphore(3)
        try {
            coroutineScope {
                titleIds.forEach { titleId ->
                    launch {
                        semaphore.withPermit {
                            try {
                                // Same shared quota as the profile enrichment (#162).
                                if (!titleId.startsWith("anime_") && getTmdbKey().isEmpty()) proxyEnrichRateLimiter.acquire()
                                val detail = getTitleDetail(titleId)
                                loaded[titleId] = WatchlistMetadata(
                                    titleId = titleId,
                                    year = detail.year.takeIf { it.isNotBlank() } ?: UNKNOWN_YEAR,
                                    genres = detail.genres.takeIf { it.isNotEmpty() }?.joinToString(","),
                                    voteAverage = detail.voteAverage.takeIf { it > 0f }
                                )
                            } catch (e: Exception) {
                                if (e is CancellationException) throw e
                                failed += titleId
                                Log.w(tag, "Error backfilling metadata for $titleId: ${e.localizedMessage}")
                            }
                        }
                    }
                }
            }
        } finally {
            // Keep what was already fetched even when the screen is closed meanwhile.
            if (loaded.isNotEmpty()) withContext(NonCancellable) {
                watchlistDao.updateWatchlistMetadataBatch(loaded.values.toList())
            }
        }
    }

    fun getSeasonProgressForTitle(titleId: String): Flow<List<DbSeasonProgress>> =
        seasonProgressDao.getForTitle(titleId)

    suspend fun setSeasonStatus(titleId: String, seasonNumber: Int, status: SeasonStatus) =
        withContext(Dispatchers.IO) {
            if (status == SeasonStatus.NOT_WATCHED) {
                seasonProgressDao.deleteForSeason(titleId, seasonNumber)
            } else {
                seasonProgressDao.upsert(
                    DbSeasonProgress(
                        titleId = titleId,
                        seasonNumber = seasonNumber,
                        status = status.name
                    )
                )
            }
        }

    val collectionCache: Flow<List<DbCollectionCache>> = collectionCacheDao.getAll()

    private suspend fun cacheCollectionInfo(
        titleId: String,
        collectionId: Int?,
        collectionName: String?,
        collectionPosterUrl: String?
    ) {
        if (collectionId == null || collectionName.isNullOrBlank()) return
        withContext(Dispatchers.IO) {
            collectionCacheDao.upsert(DbCollectionCache(titleId, collectionId, collectionName, collectionPosterUrl))
        }
    }

    val allCustomLists: Flow<List<DbCustomList>> = customListDao.getAllCustomLists()

    fun getCustomListById(listId: Int): Flow<DbCustomList?> = customListDao.getCustomListById(listId)

    fun getCustomListTitles(listId: Int): Flow<List<DbCustomListTitle>> = customListDao.getCustomListTitles(listId)

    suspend fun createCustomList(name: String, description: String): Long = withContext(Dispatchers.IO) {
        customListDao.insertCustomList(DbCustomList(name = name, description = description))
    }

    suspend fun deleteCustomList(listId: Int) = withContext(Dispatchers.IO) {
        customListDao.deleteCustomListById(listId)
        customListDao.deleteCustomListTitlesForList(listId)
    }

    suspend fun addTitleToCustomList(listId: Int, titleId: String, titleType: String, titleName: String, titlePosterUrl: String?, orderIndex: Int) = withContext(Dispatchers.IO) {
        val entry = DbCustomListTitle(
            listId = listId,
            titleId = titleId,
            titleType = titleType,
            titleName = titleName,
            titlePosterUrl = titlePosterUrl,
            orderIndex = orderIndex
        )
        customListDao.insertCustomListTitle(entry)
    }

    suspend fun removeTitleFromCustomList(id: Int) = withContext(Dispatchers.IO) {
        customListDao.deleteCustomListTitleById(id)
    }

    suspend fun restoreCustomListTitle(title: DbCustomListTitle) = withContext(Dispatchers.IO) {
        customListDao.insertCustomListTitle(title)
    }

    suspend fun updateCustomListTitleOrder(id: Int, newOrderIndex: Int) = withContext(Dispatchers.IO) {
        customListDao.updateCustomListTitleOrder(id, newOrderIndex)
    }
    suspend fun reorderCustomListTitles(items: List<DbCustomListTitle>) = withContext(Dispatchers.IO) {
        if (items.isEmpty()) return@withContext
        customListDao.updateCustomListTitlesOrder(items)
    }

    // Called from network code on background threads only: waiting for the first DataStore
    // read there is fine, and avoids sending the first requests without the user's key (#140).
    private fun getTmdbKey(): String {
        if (!preferenceManager.isLoaded) {
            return kotlinx.coroutines.runBlocking { preferenceManager.getTmdbApiKeyAsync() }
        }
        return preferenceManager.getTmdbApiKey()
    }

    private fun List<CineTitle>.dedupeByTitle(): List<CineTitle> {
        val seen = HashSet<String>()
        return filter { seen.add(it.title.trim().lowercase()) }
    }

    private fun TmdbTvResult.isLikelyAnime(): Boolean {
        val isAnimation = genreIds?.contains(16) == true
        val isJapaneseOrigin = originalLanguage == "ja" || originCountry?.contains("JP") == true
        return isAnimation && isJapaneseOrigin
    }

    suspend fun searchTitles(query: String, typeFilter: TitleType? = null): List<CineTitle> =
        searchTitlesPaged(query, typeFilter, page = 1)

    suspend fun searchTitlesPaged(query: String, typeFilter: TitleType? = null, page: Int = 1): List<CineTitle> = coroutineScope {
        if (query.trim().isEmpty()) return@coroutineScope emptyList()
        // Partial results are kept when one source fails; if every queried source fails the
        // error is rethrown so the UI shows "retry" instead of "no results" (#155).
        val failures = java.util.concurrent.ConcurrentLinkedQueue<Exception>()

        val filmsDeferred = if (typeFilter == null || typeFilter == TitleType.FILM) {
            async(Dispatchers.IO) {
                try {
                    val response = tmdbApi.searchMovie(query, page = page)
                    response.results.map { it.toCineTitle() }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Log.e(tag, "Error searching TMDB movie: ${e.localizedMessage}")
                    failures += e
                    emptyList()
                }
            }
        } else null

        val seriesResultDeferred = if (typeFilter == null || typeFilter == TitleType.SERIE || typeFilter == TitleType.ANIME) {
            async(Dispatchers.IO) {
                try {
                    tmdbApi.searchTv(query, page = page).results
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Log.e(tag, "Error searching TMDB TV: ${e.localizedMessage}")
                    failures += e
                    emptyList<TmdbTvResult>()
                }
            }
        } else null

        val animeDeferred = if (typeFilter == null || typeFilter == TitleType.ANIME) {
            async(Dispatchers.IO) {
                try {
                    val response = withJikanRateLimit { jikanApi.searchAnime(query, page = page) }
                    response.data?.map { it.toCineTitle() } ?: emptyList()
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Log.e(tag, "Error searching Jikan Anime: ${e.localizedMessage}")
                    failures += e
                    emptyList()
                }
            }
        } else null

        val films = filmsDeferred?.await() ?: emptyList()
        val tvResults = seriesResultDeferred?.await() ?: emptyList()
        val jikanAnime = animeDeferred?.await() ?: emptyList()
        val sourcesQueried = listOfNotNull(filmsDeferred, seriesResultDeferred, animeDeferred).size
        if (sourcesQueried > 0 && failures.size == sourcesQueried) throw failures.first()

        val (animeFromTmdb, pureSeries) = tvResults.partition { it.isLikelyAnime() }
        val series = if (typeFilter == null || typeFilter == TitleType.SERIE) {
            pureSeries.map { it.toCineTitle() }
        } else emptyList()

        val anime = if (typeFilter == null || typeFilter == TitleType.ANIME) {
            (jikanAnime + animeFromTmdb.map { it.toAnimeCineTitle() }).dedupeByTitle()
        } else emptyList()

        return@coroutineScope (films + series + anime).sortedByDescending { it.voteAverage }
    }

    suspend fun getTitleDetail(id: String): CineTitle = withContext(Dispatchers.IO) {
        val parts = id.split("_", limit = 2)
        if (parts.size < 2) throw IllegalArgumentException("Format ID invalide: $id")

        val prefix = parts[0]
        val rawIdString = parts[1]
        val rawId = rawIdString.toIntOrNull() ?: throw IllegalArgumentException("ID numérique invalide: $rawIdString")

        when (prefix) {
            "movie" -> {
                val movie = tmdbApi.getMovieDetail(rawId)
                val cineTitle = movie.toCineTitle()
                cacheCollectionInfo(cineTitle.id, cineTitle.collectionId, cineTitle.collectionName, cineTitle.collectionPosterUrl)
                cineTitle
            }
            "tv" -> {
                val tv = tmdbApi.getTvDetail(rawId)
                tv.toCineTitle()
            }
            "anime" -> {
                val animeResponse = withJikanRateLimit { jikanApi.getAnimeDetail(rawId) }
                animeResponse.data?.toCineTitle() ?: throw IllegalArgumentException("Anime introuvable")
            }
            else -> throw IllegalArgumentException("Type inconnu pour l'ID: $id")
        }
    }

    private suspend fun fetchCollectionDetail(collectionId: Int): TmdbCollectionDetail? {
        return try {
            tmdbApi.getCollection(collectionId)
        } catch (e: Exception) {
            Log.e(tag, "Error fetching collection $collectionId: ${e.localizedMessage}")
            null
        }
    }

    suspend fun getCollectionTitles(collectionId: Int, excludeTitleId: String? = null): List<CineTitle> =
        withContext(Dispatchers.IO) {
            val collection = fetchCollectionDetail(collectionId) ?: return@withContext emptyList()
            val posterUrl = collection.posterPath?.let { "https://image.tmdb.org/t/p/w500$it" }
            collection.parts
                .map {
                    it.toCineTitle().copy(
                        collectionId = collection.id,
                        collectionName = collection.name,
                        collectionPosterUrl = posterUrl
                    )
                }
                .filter { it.id != excludeTitleId }
                .sortedBy { it.year }
                .also { titles ->
                    titles.forEach { cacheCollectionInfo(it.id, collection.id, collection.name, posterUrl) }
                    // The whole saga, excluded title included (#165).
                    sagaSizeDao.upsert(DbSagaSize(collection.id, collection.parts.size))
                }
        }

    val sagaSizeCache: Flow<List<DbSagaSize>> = sagaSizeDao.getAll()

    private val sagaSizeResetMutex = Mutex()

    /** Drops, once per install, the sizes stored one film short by earlier versions (#165). */
    private suspend fun resetLegacySagaSizes() = sagaSizeResetMutex.withLock {
        if (preferenceManager.getSagaSizeVersion() < SAGA_SIZE_VERSION) {
            sagaSizeDao.deleteAll()
            preferenceManager.updateSagaSizeVersion(SAGA_SIZE_VERSION)
        }
    }

    /** Returns false when the size is still unknown (e.g. offline). */
    suspend fun ensureSagaSizeCached(collectionId: Int): Boolean = withContext(Dispatchers.IO) {
        resetLegacySagaSizes()
        if (sagaSizeDao.exists(collectionId)) return@withContext true
        val collection = fetchCollectionDetail(collectionId) ?: return@withContext false
        sagaSizeDao.upsert(DbSagaSize(collectionId, collection.parts.size))
        true
    }

    data class SagaInfo(
        val id: Int,
        val name: String,
        val overview: String?,
        val posterUrl: String?
    )

    suspend fun getSagaDetail(collectionId: Int): Pair<SagaInfo, List<CineTitle>>? =
        withContext(Dispatchers.IO) {
            val collection = fetchCollectionDetail(collectionId) ?: return@withContext null
            val posterUrl = collection.posterPath?.let { "https://image.tmdb.org/t/p/w500$it" }
            val info = SagaInfo(
                id = collection.id,
                name = collection.name,
                overview = collection.overview,
                posterUrl = posterUrl
            )
            val titles = collection.parts
                .map {
                    it.toCineTitle().copy(
                        collectionId = collection.id,
                        collectionName = collection.name,
                        collectionPosterUrl = posterUrl
                    )
                }
                .sortedBy { it.year }
            titles.forEach { cacheCollectionInfo(it.id, collection.id, collection.name, posterUrl) }
            sagaSizeDao.upsert(DbSagaSize(collection.id, titles.size))
            info to titles
        }

    suspend fun getWatchedTitleIds(): Set<String> = withContext(Dispatchers.IO) {
        logDao.getWatchedTitleIds().toSet()
    }

    suspend fun getTrendingOrPopular(type: TitleType): List<CineTitle> =
        getTrendingOrPopularPaged(type, page = 1)

    suspend fun getUnwatchedTrendingOrPopular(
        type: TitleType,
        targetCount: Int = 20,
        maxPagesToSearch: Int = 5,
        onFallback: () -> Unit = {}
    ): List<CineTitle> = withContext(Dispatchers.IO) {
        collectUnwatchedPages(
            watchedIds = getWatchedTitleIds(),
            targetCount = targetCount,
            maxPages = maxPagesToSearch,
            pagesPerBatch = DISCOVER_PAGES_PER_BATCH
        ) { page -> getTrendingOrPopularPaged(type, page, onFallback) }
    }

    /**
     * Carousel variant: never fails, falls back to the bundled static titles when every
     * network source is down. Paged lists use [fetchTrendingOrPopularPage] instead, so a
     * transient error surfaces as a retryable error rather than a fake end of list (#155).
     * [onFallback] tells when static titles were used, so that they can be replaced later.
     */
    suspend fun getTrendingOrPopularPaged(
        type: TitleType,
        page: Int = 1,
        onFallback: () -> Unit = {}
    ): List<CineTitle> = withContext(Dispatchers.IO) {
        try {
            fetchTrendingOrPopularPage(type, page)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.e(tag, "Trending/popular ${type.name} page $page unavailable, using static titles: ${e.localizedMessage}")
            onFallback()
            when (type) {
                TitleType.FILM -> getFallbackFilmsPaged(page)
                TitleType.SERIE -> getFallbackSeriesPaged(page)
                TitleType.ANIME -> getFallbackAnimePaged(page)
            }
        }
    }

    /**
     * Fetches one page of trending/popular titles from the network, trying each source in
     * turn. Returns an empty list only when a source answered with no results (real end of
     * list); throws the last error when every source failed (#155).
     */
    suspend fun fetchTrendingOrPopularPage(type: TitleType, page: Int = 1): List<CineTitle> = withContext(Dispatchers.IO) {
        when (type) {
            TitleType.FILM -> firstAvailableTitles(
                tag,
                TitleSource("TMDB discover movies") { tmdbApi.discoverMovies(page = page).results.map { it.toCineTitle() } },
                TitleSource("TMDB trending movies") { tmdbApi.getTrendingMovies(page = page).results.map { it.toCineTitle() } }
            )
            TitleType.SERIE -> firstAvailableTitles(
                tag,
                TitleSource("TMDB discover TV") {
                    tmdbApi.discoverTv(withoutGenres = "16", page = page)
                        .results.filterNot { it.isLikelyAnime() }.map { it.toCineTitle() }
                },
                TitleSource("TMDB trending TV") {
                    tmdbApi.getTrendingTv(page = page).results.filterNot { it.isLikelyAnime() }.map { it.toCineTitle() }
                }
            )
            TitleType.ANIME -> {
                val sources = mutableListOf<TitleSource>()
                // Jikan est souvent injoignable (504/429, reset TLS) : après un échec on le
                // court-circuite un moment pour ne pas repayer l'échec à chaque page.
                if (System.currentTimeMillis() >= jikanTopAnimeSkipUntil) {
                    sources += TitleSource("Jikan top anime") {
                        try {
                            withJikanRateLimit {
                                if (System.currentTimeMillis() < jikanTopAnimeSkipUntil) null
                                else jikanApi.getTopAnime(page = page)
                            }?.data?.map { it.toCineTitle() }
                                ?: throw java.io.IOException("Jikan temporairement ignoré")
                        } catch (e: Exception) {
                            if (e !is CancellationException) {
                                jikanTopAnimeSkipUntil = System.currentTimeMillis() + JIKAN_FAILURE_COOLDOWN_MS
                            }
                            throw e
                        }
                    }
                }
                sources += TitleSource("TMDB discover anime") {
                    tmdbApi.discoverTv(withGenres = "16", withOriginalLanguage = "ja", page = page)
                        .results.map { it.toAnimeCineTitle() }
                }
                sources += TitleSource("TMDB anime search") { searchAnimeOnTmdb(page) }
                sources += TitleSource("TMDB trending anime") {
                    tmdbApi.getTrendingTv(page = page).results.filter { it.isLikelyAnime() }.map { it.toAnimeCineTitle() }
                }
                firstAvailableTitles(tag, *sources.toTypedArray())
            }
        }
    }

    private suspend fun searchAnimeOnTmdb(page: Int): List<CineTitle> {
        val searchKeywords = listOf(
            "anime", "naruto", "one piece", "dragon ball", "attack on titan",
            "demon slayer", "bleach", "jujutsu kaisen", "hunter x hunter", "my hero academia"
        )
        val query = searchKeywords.getOrElse((page - 1) % searchKeywords.size) { "anime" }
        val searchPage = ((page - 1) / searchKeywords.size) + 1
        return tmdbApi.searchTv(query = query, page = searchPage).results
            .filter { it.isLikelyAnime() || it.originalLanguage == "ja" }
            .map { it.toAnimeCineTitle() }
    }

    private fun TmdbMovieResult.toCineTitle(): CineTitle {
        val y = releaseDate?.take(4) ?: "N/A"
        val poster = if (posterPath != null) "https://image.tmdb.org/t/p/w500$posterPath" else null
        return CineTitle(
            id = "movie_$id",
            type = TitleType.FILM,
            title = title ?: "Anime sans titre",
            year = y,
            posterUrl = poster,
            synopsis = overview ?: "",
            genres = emptyList(),
            voteAverage = (voteAverage ?: 0f) / 2f
        )
    }

    private fun TmdbTvResult.toCineTitle(): CineTitle {
        val y = firstAirDate?.take(4) ?: "N/A"
        val poster = if (posterPath != null) "https://image.tmdb.org/t/p/w500$posterPath" else null
        return CineTitle(
            id = "tv_$id",
            type = TitleType.SERIE,
            title = name,
            year = y,
            posterUrl = poster,
            synopsis = overview ?: "",
            genres = emptyList(),
            voteAverage = (voteAverage ?: 0f) / 2f
        )
    }

    private fun TmdbTvResult.toAnimeCineTitle(): CineTitle {
        val y = firstAirDate?.take(4) ?: "N/A"
        val poster = if (posterPath != null) "https://image.tmdb.org/t/p/w500$posterPath" else null
        return CineTitle(
            id = "tv_$id",
            type = TitleType.ANIME,
            title = name,
            year = y,
            posterUrl = poster,
            synopsis = overview ?: "",
            genres = emptyList(),
            voteAverage = (voteAverage ?: 0f) / 2f
        )
    }

    private fun TmdbMovieDetail.toCineTitle(): CineTitle {
        val y = releaseDate?.take(4) ?: "N/A"
        val poster = if (posterPath != null) "https://image.tmdb.org/t/p/w500$posterPath" else null
        return CineTitle(
            id = "movie_$id",
            type = TitleType.FILM,
            title = title ?: "Anime sans titre",
            year = y,
            posterUrl = poster,
            synopsis = overview ?: "",
            genres = genres?.mapNotNull { it?.name } ?: emptyList(),
            voteAverage = (voteAverage ?: 0f) / 2f,
            // Director(s) from the crew, not the first actors (#141).
            studioOrDirector = credits?.crew.directorNames(),
            cast = credits?.cast.topCastNames(),
            collectionId = belongsToCollection?.id,
            collectionName = belongsToCollection?.name,
            collectionPosterUrl = belongsToCollection?.posterPath?.let { "https://image.tmdb.org/t/p/w500$it" },
            runtime = runtime
        )
    }

    private fun TmdbTvDetail.isLikelyAnime(): Boolean {
        val isAnimation = genres?.any { it.id == 16 } == true
        val isJapaneseOrigin = originalLanguage == "ja" || originCountry?.contains("JP") == true
        return isAnimation && isJapaneseOrigin
    }

    private fun TmdbTvDetail.toCineTitle(): CineTitle {
        val y = firstAirDate?.take(4) ?: "N/A"
        val poster = if (posterPath != null) "https://image.tmdb.org/t/p/w500$posterPath" else null
        return CineTitle(
            id = "tv_$id",
            type = if (isLikelyAnime()) TitleType.ANIME else TitleType.SERIE,
            title = name,
            year = y,
            posterUrl = poster,
            synopsis = overview ?: "",
            genres = genres?.mapNotNull { it?.name } ?: emptyList(),
            voteAverage = (voteAverage ?: 0f) / 2f,
            studioOrDirector = creatorLabel(),
            cast = credits?.cast.topCastNames(),
            seasons = seasons?.map { CineSeason(it.seasonNumber, it.name, it.episodeCount) } ?: emptyList()
            ,
            runtime = episodeRunTime?.firstOrNull()
        )
    }

    private fun JikanAnimeData.toCineTitle(): CineTitle {
        val y = year?.toString() ?: "N/A"
        val poster = images?.jpg?.largeImageUrl ?: images?.jpg?.imageUrl
        val studio = studios?.firstOrNull { it != null }?.name
        val mappedSeasons = if (episodes != null) {
            listOf(CineSeason(1, "Saison Unique", episodes))
        } else emptyList()

        return CineTitle(
            id = "anime_$malId",
            type = TitleType.ANIME,
            title = title ?: "Anime sans titre",
            year = y,
            posterUrl = poster,
            synopsis = synopsis ?: "",
            genres = genres?.mapNotNull { it?.name } ?: emptyList(),
            voteAverage = (score ?: 0f) / 2f,
            studioOrDirector = studio,
            seasons = mappedSeasons
        )
    }

    private fun getFallbackFilmsPaged(page: Int): List<CineTitle> {
        val films = getFallbackFilms()
        val pageSize = 5
        val fromIndex = (page - 1) * pageSize
        if (fromIndex >= films.size) return emptyList()
        return films.subList(fromIndex, minOf(fromIndex + pageSize, films.size))
    }

    private fun getFallbackSeriesPaged(page: Int): List<CineTitle> {
        val series = getFallbackSeries()
        val pageSize = 5
        val fromIndex = (page - 1) * pageSize
        if (fromIndex >= series.size) return emptyList()
        return series.subList(fromIndex, minOf(fromIndex + pageSize, series.size))
    }

    private fun getFallbackAnimePaged(page: Int): List<CineTitle> {
        val anime = getFallbackAnime()
        val pageSize = 5
        val fromIndex = (page - 1) * pageSize
        if (fromIndex >= anime.size) return emptyList()
        return anime.subList(fromIndex, minOf(fromIndex + pageSize, anime.size))
    }

    private fun getFallbackFilms(): List<CineTitle> = listOf(
        CineTitle("movie_27205", TitleType.FILM, "Inception", "2010", "https://image.tmdb.org/t/p/w500/aeG07bS9Z6g0D8U5I14kY2q0bM5.jpg", "Un voleur de secrets industriels utilise le subconscient.", listOf("Action", "Science-Fiction"), 4.4f, "Christopher Nolan"),
        CineTitle("movie_157336", TitleType.FILM, "Interstellar", "2014", "https://image.tmdb.org/t/p/w500/gEU2vYvKext9hqg6vXXndccOWmO.jpg", "Un voyage interstellaire pour sauver l'humanité.", listOf("Aventure", "Science-Fiction"), 4.3f, "Christopher Nolan"),
        CineTitle("movie_680", TitleType.FILM, "Pulp Fiction", "1994", "https://image.tmdb.org/t/p/w500/fIE3lYTE9An6Y8Zg8f2clg6cuyp.jpg", "L'odyssée sanglante et ironique de truands de bas étage.", listOf("Thriller", "Crime"), 4.5f, "Quentin Tarantino"),
        CineTitle("movie_129", TitleType.FILM, "Le Voyage de Chihiro", "2001", "https://image.tmdb.org/t/p/w500/39wmItIWsg6s9XRY7gZg92zAsas.jpg", "Une jeune fille se retrouve bloquée dans le monde des esprits.", listOf("Animation", "Fantastique"), 4.6f, "Hayao Miyazaki"),
        CineTitle("movie_155", TitleType.FILM, "The Dark Knight", "2008", "https://image.tmdb.org/t/p/w500/qJ2tW6WMUDux911r6m7haRef0WH.jpg", "Batman face au Joker dans Gotham City.", listOf("Action", "Crime", "Drame"), 4.5f, "Christopher Nolan"),
        CineTitle("movie_550", TitleType.FILM, "Fight Club", "1999", "https://image.tmdb.org/t/p/w500/pB8BM7pdSp6B6Ih7QZ4DrQ3PmJK.jpg", "Un employé de bureau insomniaque fonde un club de combat clandestin.", listOf("Drame", "Thriller"), 4.4f, "David Fincher"),
        CineTitle("movie_603", TitleType.FILM, "The Matrix", "1999", "https://image.tmdb.org/t/p/w500/f89U3ADr1oiB1s9GkdPOEpXUk5H.jpg", "Un pirate informatique découvre la véritable nature de sa réalité.", listOf("Action", "Science-Fiction"), 4.4f, "Lana Wachowski"),
        CineTitle("movie_13", TitleType.FILM, "Forrest Gump", "1994", "https://image.tmdb.org/t/p/w500/arw2VCBveWOVZr6pxd9XTd1TdQa.jpg", "L'histoire touchante d'un homme simple d'esprit à travers l'histoire américaine.", listOf("Comédie", "Drame", "Romance"), 4.4f, "Robert Zemeckis"),
        CineTitle("movie_98", TitleType.FILM, "Gladiator", "2000", "https://image.tmdb.org/t/p/w500/ty8TGRuvJLPUmAR1H1nRIsgwvim.jpg", "Un général romain trahi cherche vengeance en tant que gladiateur.", listOf("Action", "Aventure", "Drame"), 4.3f, "Ridley Scott"),
        CineTitle("movie_496243", TitleType.FILM, "Parasite", "2019", "https://image.tmdb.org/t/p/w500/7IiTTgloJzvGI1TAYymCfbfl3vT.jpg", "Toute la famille de Ki-taek est au chômage et s'infiltre dans une riche famille.", listOf("Comédie", "Drame", "Thriller"), 4.5f, "Bong Joon-ho")
    )

    private fun getFallbackSeries(): List<CineTitle> = listOf(
        CineTitle("tv_1396", TitleType.SERIE, "Breaking Bad", "2008", "https://image.tmdb.org/t/p/w500/ztk6scNlh6g69gXv7qPG9836g9n.jpg", "Un prof de chimie malade devient baron de la drogue.", listOf("Drame", "Crime"), 4.5f, "Vince Gilligan"),
        CineTitle("tv_1399", TitleType.SERIE, "Game of Thrones", "2011", "https://image.tmdb.org/t/p/w500/1XS19CfS3Z79YvHG6go4gH6gX4C.jpg", "Lutte de pouvoir pour le trône de fer de Westeros.", listOf("Drame", "Fantastique"), 4.2f, "David Benioff"),
        CineTitle("tv_456", TitleType.SERIE, "The Simpsons", "1989", "https://image.tmdb.org/t/p/w500/77u7S2bAt795X8p66A59fXnJ8jX.jpg", "Le quotidien déjanté d'une famille de Springfield.", listOf("Animation", "Comédie"), 4.0f, "Matt Groening"),
        CineTitle("tv_66732", TitleType.SERIE, "Stranger Things", "2016", "https://image.tmdb.org/t/p/w500/49WJfeN0moxb9IPfGn8AIqMGskD.jpg", "Dans une petite ville, un jeune garçon disparaît mystérieusement.", listOf("Drame", "Fantastique", "Mystère"), 4.3f, "The Duffer Brothers"),
        CineTitle("tv_94605", TitleType.SERIE, "Arcane", "2021", "https://image.tmdb.org/t/p/w500/fqldf2t8ztc9aiwn3k6mlX3tvRT.jpg", "Au milieu du conflit entre les villes jumelles de Piltover et Zaun, deux sœurs se battent.", listOf("Animation", "Action", "Science-Fiction"), 4.6f, "Christian Linke"),
        CineTitle("tv_87108", TitleType.SERIE, "Chernobyl", "2019", "https://image.tmdb.org/t/p/w500/hlLXt2tOPT6RRnjiUmoxyG1LTFi.jpg", "L'histoire de la catastrophe nucléaire de 1986 et les sacrifices consentis.", listOf("Drame", "Histoire"), 4.5f, "Craig Mazin"),
        CineTitle("tv_60059", TitleType.SERIE, "Better Call Saul", "2015", "https://image.tmdb.org/t/p/w500/fC2HDm5t0kHl7mTm7jxMR31b7by.jpg", "Les péripéties de l'avocat véreux Jimmy McGill avant Breaking Bad.", listOf("Comédie", "Crime", "Drame"), 4.3f, "Vince Gilligan"),
        CineTitle("tv_100088", TitleType.SERIE, "The Last of Us", "2023", "https://image.tmdb.org/t/p/w500/uKvVjHNqB5VmOrdxqAt2V7JMrRI.jpg", "Un survivant endurci escorte une jeune fille à travers une Amérique ravagée.", listOf("Action", "Aventure", "Drame"), 4.3f, "Craig Mazin")
    )

    private fun getFallbackAnime(): List<CineTitle> = listOf(
        CineTitle("anime_5114", TitleType.ANIME, "Fullmetal Alchemist: Brotherhood", "2009", "https://cdn.myanimelist.net/images/anime/1208/94745l.jpg", "Deux frères alchimistes cherchent à récupérer leurs corps.", listOf("Action", "Drame", "Fantastique"), 4.6f, "Bones"),
        CineTitle("anime_38524", TitleType.ANIME, "Shingeki no Kyojin Season 3 Part 2", "2019", "https://cdn.myanimelist.net/images/anime/1517/100633l.jpg", "La reconquêté du Mur Maria commence, face aux Titans.", listOf("Action", "Drame", "Mystère"), 4.5f, "Wit Studio"),
        CineTitle("anime_21", TitleType.ANIME, "One Piece", "1999", "https://cdn.myanimelist.net/images/anime/1244/138851l.jpg", "Monkey D. Luffy explore Grand Line à la recherche du trésor ultime.", listOf("Action", "Aventure", "Comédie"), 4.4f, "Toei Animation"),
        CineTitle("anime_1535", TitleType.ANIME, "Death Note", "2006", "https://cdn.myanimelist.net/images/anime/9/9444l.jpg", "Un lycéen découvre un cahier capable de tuer quiconque y voit son nom écrit.", listOf("Mystère", "Psychologique", "Thriller"), 4.3f, "Madhouse"),
        CineTitle("anime_38000", TitleType.ANIME, "Demon Slayer: Kimetsu no Yaiba", "2019", "https://cdn.myanimelist.net/images/anime/1286/99889l.jpg", "Tanjiro cherche un remède pour sa sœur transformée en démon.", listOf("Action", "Fantastique"), 4.3f, "ufotable"),
        CineTitle("anime_40748", TitleType.ANIME, "Jujutsu Kaisen", "2020", "https://cdn.myanimelist.net/images/anime/1171/109222l.jpg", "Un lycéen rejoint une organisation secrète d'exorcistes.", listOf("Action", "Fantastique"), 4.3f, "MAPPA"),
        CineTitle("anime_11061", TitleType.ANIME, "Hunter x Hunter (2011)", "2011", "https://cdn.myanimelist.net/images/anime/1337/99013l.jpg", "Gon veut devenir Hunter pour retrouver son père disparu.", listOf("Action", "Aventure", "Fantastique"), 4.5f, "Madhouse"),
        CineTitle("anime_1735", TitleType.ANIME, "Naruto Shippuden", "2007", "https://cdn.myanimelist.net/images/anime/1565/111305l.jpg", "Naruto s'entraîne sans relâche pour ramener Sasuke et protéger son village.", listOf("Action", "Aventure"), 4.2f, "Studio Pierrot"),
        CineTitle("anime_9253", TitleType.ANIME, "Steins;Gate", "2011", "https://cdn.myanimelist.net/images/anime/1935/127974l.jpg", "Des jeunes chercheurs découvrent le moyen d'envoyer des messages dans le passé.", listOf("Science-Fiction", "Thriller"), 4.5f, "White Fox"),
        CineTitle("anime_31964", TitleType.ANIME, "My Hero Academia", "2016", "https://cdn.myanimelist.net/images/anime/10/79238l.jpg", "Dans un monde de super-héros, un garçon sans pouvoir rêve de devenir le numéro un.", listOf("Action", "Aventure"), 4.1f, "Bones"),
        CineTitle("anime_22319", TitleType.ANIME, "Tokyo Ghoul", "2014", "https://cdn.myanimelist.net/images/anime/1498/134443l.jpg", "Un étudiant devient demi-ghoul après une attaque mystérieuse.", listOf("Action", "Horreur", "Mystère"), 4.0f, "Studio Pierrot"),
        CineTitle("anime_1575", TitleType.ANIME, "Code Geass: Lelouch of the Rebellion", "2006", "https://cdn.myanimelist.net/images/anime/1032/135088l.jpg", "Un prince exilé obtient un pouvoir absolu pour renverser un empire.", listOf("Action", "Drame", "Mecha"), 4.4f, "Sunrise"),
        CineTitle("anime_44511", TitleType.ANIME, "Chainsaw Man", "2022", "https://cdn.myanimelist.net/images/anime/1806/126216l.jpg", "Un jeune homme fusionne avec son chien démon tronçonneuse.", listOf("Action", "Horreur", "Fantastique"), 4.2f, "MAPPA"),
        CineTitle("anime_269", TitleType.ANIME, "Bleach", "2004", "https://cdn.myanimelist.net/images/anime/3/40451l.jpg", "Ichigo Kurosaki devient Shinigami pour défendre les humains contre les Hollows.", listOf("Action", "Aventure", "Fantastique"), 4.0f, "Studio Pierrot"),
        CineTitle("anime_11757", TitleType.ANIME, "Sword Art Online", "2012", "https://cdn.myanimelist.net/images/anime/11/39717l.jpg", "Des joueurs sont piégés dans un jeu de réalité virtuelle mortel.", listOf("Action", "Aventure", "Romance"), 3.7f, "A-1 Pictures")
    )

    // ==========================================
    // DATA EXPORT & IMPORT (BACKUP / RESTORE)
    // ==========================================

    suspend fun exportBackupJson(): String = backupRepository.exportBackupJson()

    // ==========================================
    // STATISTIQUES DU PROFIL (issue #29)
    // ==========================================

    // Cache en mémoire des métadonnées détaillées par titre afin d'éviter
    // des appels réseau redondants lors du calcul des stats du profil.
    
private fun DbTitleMetaCache.toTitleMeta(): TitleMeta {
    return TitleMeta(
        genres = if (genres.isBlank()) emptyList() else genres.split(",").map { it.trim() }.filter { it.isNotEmpty() },
        studioOrDirector = studioOrDirector,
        voteAverage = voteAverage,
        runtime = runtime
    )
}

private fun TitleMeta.toDbTitleMetaCache(titleId: String): DbTitleMetaCache {
    return DbTitleMetaCache(
        titleId = titleId,
        genres = genres.joinToString(","),
        studioOrDirector = studioOrDirector,
        voteAverage = voteAverage,
        runtime = runtime
    )
}

    private val titleMetaCache = ConcurrentHashMap<String, TitleMeta>()

    val titleMetaCacheFlow: Flow<List<DbTitleMetaCache>> = titleMetaCacheDao?.getAllFlow()
        ?.onEach { list ->
            list.forEach { item ->
                titleMetaCache[item.titleId] = item.toTitleMeta()
            }
        } ?: flowOf(emptyList())

    suspend fun loadTitleMetaCacheFromDb() = withContext(Dispatchers.IO) {
        if (titleMetaCacheDao == null) return@withContext
        val now = System.currentTimeMillis()
        // Title metadata (genres, runtime, director) is near-immutable and is what the Profile
        // stats are built from: never purge it by age, refresh it instead (#154).
        try {
            collectionCacheDao.deleteExpired(now - CACHE_TTL_MS)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
        }
        try {
            if (preferenceManager.getTitleMetaVersion() < TITLE_META_VERSION) {
                titleMetaCacheDao.invalidateTmdbDirectors()
                preferenceManager.updateTitleMetaVersion(TITLE_META_VERSION)
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            Log.w(tag, "title_meta_cache invalidation failed: ${e.localizedMessage}")
        }
        val cached = titleMetaCacheDao.getAllList()
        cached.forEach { item ->
            titleMetaCache[item.titleId] = item.toTitleMeta()
        }
    }

    // Récupère les métadonnées détaillées pour tous les titres journalisés.
    // Limité à 3 appels réseau simultanés pour TMDB et espacé avec contrôle de rate-limit pour Jikan.
    suspend fun enrichLogMetadata(logs: List<DbLogEntry>) = coroutineScope {
        val uniqueTitles = logs.map { it.titleId }.distinct()
        val now = System.currentTimeMillis()

        val stale = mutableListOf<String>()
        if (titleMetaCacheDao != null) {
            val dbCached = uniqueTitles.chunked(SQLITE_MAX_VARIABLES).flatMap { titleMetaCacheDao.getByTitleIds(it) }
            dbCached.forEach { item ->
                // Stale entries are still served (stale-while-revalidate, #154).
                titleMetaCache[item.titleId] = item.toTitleMeta()
                if (item.cachedAt != 0L && (now - item.cachedAt) > CACHE_TTL_MS) stale += item.titleId
            }
        }

        fun canRetry(titleId: String) = (now - (failedFetchCache[titleId] ?: 0L)) > FAILED_RETRY_COOLDOWN_MS
        val missing = uniqueTitles.filter { titleId ->
            !titleMetaCache.containsKey(titleId) && canRetry(titleId)
        } + stale.filter(::canRetry).take(STALE_META_REFRESH_BATCH)
        if (missing.isEmpty()) return@coroutineScope

        val (animeTitles, nonAnimeTitles) = missing.partition { it.startsWith("anime_") }
        val newEntries = ConcurrentHashMap<String, DbTitleMetaCache>()
        val nonAnimeSemaphore = Semaphore(3)
        val nonAnimeJobs = nonAnimeTitles.map { titleId ->
            async(Dispatchers.IO) {
                nonAnimeSemaphore.withPermit {
                    try {
                        // Through the shared proxy, a big import would otherwise burst past its
                        // per-IP quota and every 429 would be swallowed as a failed title (#162).
                        if (getTmdbKey().isEmpty()) proxyEnrichRateLimiter.acquire()
                        val detail = getTitleDetail(titleId)
                        val meta = TitleMeta(
                            genres = detail.genres,
                            studioOrDirector = detail.studioOrDirector,
                            voteAverage = detail.voteAverage,
                            runtime = detail.runtime
                        )
                        titleMetaCache[titleId] = meta
                        newEntries[titleId] = meta.toDbTitleMetaCache(titleId)
                        failedFetchCache.remove(titleId)
                    } catch (e: Exception) {
                        // Leaving the screen is not a failure of the title (#163).
                        if (e is CancellationException) throw e
                        failedFetchCache[titleId] = System.currentTimeMillis()
                        Log.w(tag, "enrichLogMetadata: impossible de charger $titleId: ${e.localizedMessage}")
                    }
                }
            }
        }

        val animeJobs = async(Dispatchers.IO) {
            animeTitles.forEach { titleId ->
                try {
                    val detail = getTitleDetail(titleId)
                    val meta = TitleMeta(
                        genres = detail.genres,
                        studioOrDirector = detail.studioOrDirector,
                        voteAverage = detail.voteAverage,
                        runtime = detail.runtime
                    )
                    titleMetaCache[titleId] = meta
                    newEntries[titleId] = meta.toDbTitleMetaCache(titleId)
                    failedFetchCache.remove(titleId)
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    failedFetchCache[titleId] = System.currentTimeMillis()
                    Log.w(tag, "enrichLogMetadata: impossible de charger $titleId: ${e.localizedMessage}")
                }
            }
        }

        try {
            nonAnimeJobs.awaitAll()
            animeJobs.await()
        } finally {
            // Keep the metadata already fetched even when the caller is cancelled (#163).
            if (newEntries.isNotEmpty() && titleMetaCacheDao != null) {
                withContext(Dispatchers.IO + NonCancellable) {
                    titleMetaCacheDao.upsertAll(newEntries.values.toList())
                }
            }
        }
    }

    // Calcule l'ensemble des statistiques du profil à partir des logs et
    // des métadonnées enrichies disponibles dans le cache local.
    fun getProfileStats(logs: List<DbLogEntry>, watchlist: List<DbWatchlist>): ProfileStats {
        if (logs.isEmpty()) return ProfileStats()

        val totalLogs = logs.size
        val averageScore = logs.averageNote()
        val rewatchCount = logs.count { it.revisionnage }

        // Récupération des métadonnées disponibles (titres déjà chargés)
        val enriched = logs.mapNotNull { log -> titleMetaCache[log.titleId]?.let { log to it } }
        val distinctTitles = logs.mapTo(HashSet()) { it.titleId }
        val titlesWithMetadata = distinctTitles.count { titleMetaCache.containsKey(it) }

        // Top genres (sur les titres enrichis)
        val topGenres = enriched
            .flatMap { (_, meta) -> meta.genres }
            .groupingBy { it }.eachCount()
            .toList().sortedByDescending { it.second }.take(5)

        // Top réalisateurs / studios
        val topDirectorsOrStudios = enriched
            .groupingBy { (_, meta) -> meta.studioOrDirector ?: return@groupingBy "Inconnu" }
            .eachCount()
            .filterKeys { it != "Inconnu" && it != "N/A" && it.isNotBlank() }
            .toList().sortedByDescending { it.second }.take(5)

        // Streak de visionnage (jours consécutifs avec au moins un log)
        val (currentStreak, maxStreak) = computeStreaks(logs.map { it.dateVue })

        // Année la plus productive (nombre de visionnages par année civile)
        val cal = Calendar.getInstance()
        val mostProductiveYear = logs
            .groupingBy { log ->
                cal.timeInMillis = log.dateVue
                cal.get(Calendar.YEAR).toString()
            }
            .eachCount()
            .maxByOrNull { it.value }
            ?.let { it.key to it.value }

        // Activité et note moyenne sur 12 mois glissants, par (année, mois) (#164)
        val monthlySeries = buildMonthlySeries(logs, months = 12)

        // Comparaison note perso vs. note communauté
        val deltas = enriched.filter { (log, _) -> log.isRated }.map { (log, meta) -> log.note - meta.voteAverage }
        val communityScoreDelta = if (deltas.isNotEmpty()) deltas.average().toFloat() else null

        // Temps total estimé (somme des runtimes des titres uniques)
        val totalRuntimeMinutes = logs
            .mapNotNull { log -> titleMetaCache[log.titleId]?.runtime }
            .sum()

        return ProfileStats(
            totalLogs = totalLogs,
            averageScore = averageScore,
            rewatchCount = rewatchCount,
            currentStreak = currentStreak,
            maxStreak = maxStreak,
            mostProductiveYear = mostProductiveYear,
            monthlySeries = monthlySeries,
            topGenres = topGenres,
            topDirectorsOrStudios = topDirectorsOrStudios,
            communityScoreDelta = communityScoreDelta,
            totalRuntimeMinutes = totalRuntimeMinutes,
            titlesWithMetadata = titlesWithMetadata,
            distinctTitles = distinctTitles.size
        )
    }

    suspend fun exportBackupCsv(): String = backupRepository.exportBackupCsv()

    suspend fun importBackup(content: String): ImportSummary = backupRepository.importBackup(content)
}
