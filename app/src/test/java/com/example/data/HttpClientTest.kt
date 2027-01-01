package com.example.data

import com.example.BuildConfig
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.Proxy
import java.util.concurrent.TimeUnit

/** #188: errors were cached like any other response, for up to 24 h. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HttpClientTest {

    @get:Rule
    val cacheDir = TemporaryFolder()

    private val server = MockWebServer()
    private lateinit var client: OkHttpClient

    @Before
    fun setup() {
        server.start()
        client = buildHttpClient(cacheDir.root).newBuilder().proxy(Proxy.NO_PROXY).build()
    }

    @After
    fun tearDown() {
        client.cache?.close()
        server.shutdown()
    }

    private fun get(path: String, maxAgeSeconds: Int? = null): String {
        val request = Request.Builder().url(server.url(path))
        if (maxAgeSeconds != null) {
            request.cacheControl(CacheControl.Builder().maxAge(maxAgeSeconds, TimeUnit.SECONDS).build())
        }
        return client.newCall(request.build()).execute().use { "${it.code} ${it.body?.string()}" }
    }

    @Test
    fun errors_areNotCached() {
        // The statuses OkHttp caches, 404 first.
        listOf(404, 405, 410, 414, 501).forEach { status ->
            server.enqueue(MockResponse().setResponseCode(status).setHeader("Cache-Control", "public, max-age=86400"))
            server.enqueue(MockResponse().setBody("found"))

            assertEquals("$status ", get("/movie/$status"))
            assertEquals("200 found", get("/movie/$status"))
        }
        assertEquals(10, server.requestCount)
    }

    @Test
    fun successes_areCached_andRenewedByA304() {
        server.enqueue(MockResponse().setBody("Alien").setHeader("ETag", "v1").setHeader("Cache-Control", "no-store"))
        server.enqueue(MockResponse().setResponseCode(304))

        assertEquals("200 Alien", get("/movie/1"))
        assertEquals("200 Alien", get("/movie/1"))
        assertEquals(1, server.requestCount)

        // Asks the server whether the cached response is still valid: it is, and stays cached.
        assertEquals("200 Alien", get("/movie/1", maxAgeSeconds = 0))
        assertEquals("200 Alien", get("/movie/1"))
        assertEquals(2, server.requestCount)
    }

    @Test
    fun theUserAgent_isTheApp() {
        server.enqueue(MockResponse())
        get("/trending/movie/week")

        assertEquals(
            "CineLog/${BuildConfig.VERSION_NAME} (Android; +https://github.com/DZTic/CineLog)",
            server.takeRequest().getHeader("User-Agent")
        )
    }
}
