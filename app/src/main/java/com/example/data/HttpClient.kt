package com.example.data

import com.example.BuildConfig
import okhttp3.Cache
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.logging.HttpLoggingInterceptor
import java.io.File
import java.net.HttpURLConnection.HTTP_NOT_MODIFIED
import java.util.concurrent.TimeUnit

/** Says who is calling: a browser's name is what bots send, and is misleading for the APIs (#188). */
internal val USER_AGENT = "CineLog/${BuildConfig.VERSION_NAME} (Android; +https://github.com/DZTic/CineLog)"

/** HTTP client shared by TMDB and Jikan, with a disk cache in [cacheDir] when there is one. */
internal fun buildHttpClient(cacheDir: File?): OkHttpClient {
    val builder = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            chain.proceed(chain.request().newBuilder().header("User-Agent", USER_AGENT).build())
        }

    if (cacheDir != null) {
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

    return builder.addNetworkInterceptor(CacheDurationInterceptor()).build()
}

/**
 * Network interceptor choosing how long a response is cached. Errors are not: OkHttp keeps a 404,
 * among others, as long as its header says, so a title stayed missing for up to 24 h (#188).
 */
internal class CacheDurationInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        // A 304 renews the cached response, which takes its headers.
        val cacheable = response.isSuccessful || response.code == HTTP_NOT_MODIFIED
        val path = chain.request().url.encodedPath
        return response.newBuilder()
            .header("Cache-Control", if (cacheable) "public, max-age=${maxAgeSeconds(path)}" else "no-store")
            .build()
    }

    private fun maxAgeSeconds(path: String): Int = when {
        path.contains("trending") || path.contains("discover") || path.contains("top/anime") -> 3600
        path.contains("search") || path.endsWith("/anime") -> 300
        path.contains("movie/") || path.contains("tv/") || path.contains("collection/") || path.contains("/full") -> 86400
        else -> 300
    }
}
