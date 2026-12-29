package com.example.di

import android.content.Context
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.core.app.ApplicationProvider
import com.example.data.JikanApiService
import com.example.data.Repository
import com.example.data.TitleType
import com.example.data.TmdbApiService
import com.example.navigation.ScreenDestination
import com.example.ui.discover.DiscoverViewModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.android.ext.koin.androidContext
import org.koin.androidx.compose.koinViewModel
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.lang.reflect.Proxy

/** Koin takes the SavedStateHandle from the navigation entry, which `get()` alone cannot show. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DiscoverInjectionTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Before
    fun setup() {
        stopKoin()
        val offlineRepository = module {
            single {
                Repository(
                    logDao = get(), watchlistDao = get(), customListDao = get(), seasonProgressDao = get(),
                    collectionCacheDao = get(), sagaSizeDao = get(), titleMetaCacheDao = get(),
                    preferenceManager = get(), context = get(),
                    tmdbApiOverride = offline(TmdbApiService::class.java),
                    jikanApiOverride = offline(JikanApiService::class.java)
                )
            }
        }
        startKoin {
            androidContext(ApplicationProvider.getApplicationContext<Context>())
            modules(appModules + offlineRepository)
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> offline(type: Class<T>): T =
        Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, _, _ -> throw IOException("offline") } as T

    @After
    fun tearDown() = stopKoin()

    @Test
    fun discover_isCreatedFromItsNavigationEntry() {
        lateinit var viewModel: DiscoverViewModel
        composeTestRule.setContent {
            NavHost(rememberNavController(), startDestination = ScreenDestination.Discover) {
                composable<ScreenDestination.Discover> { viewModel = koinViewModel() }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.runOnUiThread { viewModel.setFilter(TitleType.SERIE) }
        assertEquals(TitleType.SERIE, viewModel.selectedFilter.value)
    }
}
