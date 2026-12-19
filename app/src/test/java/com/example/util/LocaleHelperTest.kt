package com.example.util

import android.content.Context
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.test.core.app.ApplicationProvider
import com.example.data.PreferenceManager
import com.example.ui.settings.SettingsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LocaleHelperTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var preferenceManager: PreferenceManager
    private lateinit var viewModel: SettingsViewModel
    private lateinit var context: Context

    @Before
    fun setup() = runTest(testDispatcher) {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext<Context>()
        preferenceManager = PreferenceManager(context)
        preferenceManager.updateAppLanguage("system")
        advanceUntilIdle()
        viewModel = SettingsViewModel(preferenceManager, ioDispatcher = testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun testLanguageSelectionAndPersistence() = runTest(testDispatcher) {
        assertEquals("system", viewModel.appLanguage.value)

        viewModel.setAppLanguage("en").join()
        advanceUntilIdle()
        assertEquals("en", viewModel.appLanguage.value)
        assertEquals("en", preferenceManager.appLanguageFlow.first())
        assertEquals("en", preferenceManager.getAppLanguageAsync())

        viewModel.setAppLanguage("fr").join()
        advanceUntilIdle()
        assertEquals("fr", viewModel.appLanguage.value)
        assertEquals("fr", preferenceManager.appLanguageFlow.first())
        assertEquals("fr", preferenceManager.getAppLanguageAsync())
    }

    @Test
    fun applyLanguage_setsTheAppLanguageAndSystemClearsIt() {
        // AppCompat needs a live AppCompatActivity to reach the per-app language API.
        val controller = Robolectric.buildActivity(LocaleTestActivity::class.java).setup()
        try {
            LocaleHelper.applyLanguage(LocaleHelper.LANG_EN)
            assertEquals("en", AppCompatDelegate.getApplicationLocales().toLanguageTags())
            assertEquals(LocaleHelper.LANG_EN, LocaleHelper.currentLanguage())

            LocaleHelper.applyLanguage(LocaleHelper.LANG_SYSTEM)
            assertTrue(AppCompatDelegate.getApplicationLocales().isEmpty)
            assertEquals(LocaleHelper.LANG_SYSTEM, LocaleHelper.currentLanguage())
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun settingsViewModel_appliesTheChosenLanguage() = runTest(testDispatcher) {
        val controller = Robolectric.buildActivity(LocaleTestActivity::class.java).setup()
        try {
            viewModel.setAppLanguage("en").join()
            assertEquals(LocaleHelper.LANG_EN, LocaleHelper.currentLanguage())
            viewModel.setAppLanguage("system").join()
            assertEquals(LocaleHelper.LANG_SYSTEM, LocaleHelper.currentLanguage())
        } finally {
            controller.pause().stop().destroy()
        }
    }
}

class LocaleTestActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        setTheme(androidx.appcompat.R.style.Theme_AppCompat_DayNight_NoActionBar)
        super.onCreate(savedInstanceState)
    }
}
