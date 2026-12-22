package com.example.ui.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.PreferenceManager
import com.example.ui.theme.AppThemeMode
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SettingsViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var preferenceManager: PreferenceManager
    private lateinit var viewModel: SettingsViewModel

    @Before
    fun setup() = runTest(testDispatcher) {
        Dispatchers.setMain(testDispatcher)
        val context = ApplicationProvider.getApplicationContext<Context>()
        preferenceManager = PreferenceManager(context)
        preferenceManager.updateThemeMode("DARK")
        preferenceManager.updateDynamicColorEnabled(false)
        preferenceManager.updateHideCommunityRatings(false)
        preferenceManager.updateTmdbApiKey("")
        advanceUntilIdle()
        viewModel = SettingsViewModel(preferenceManager, ioDispatcher = testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun testThemeModePersistence() = runTest(testDispatcher) {
        assertEquals(AppThemeMode.DARK, viewModel.themeMode.value)

        viewModel.setThemeMode(AppThemeMode.LIGHT).join()
        advanceUntilIdle()
        assertEquals(AppThemeMode.LIGHT, viewModel.themeMode.value)
        assertEquals("LIGHT", preferenceManager.themeModeFlow.first())
        assertEquals("LIGHT", preferenceManager.getThemeModeAsync())

        viewModel.setThemeMode(AppThemeMode.SYSTEM).join()
        advanceUntilIdle()
        assertEquals(AppThemeMode.SYSTEM, viewModel.themeMode.value)
        assertEquals("SYSTEM", preferenceManager.themeModeFlow.first())
        assertEquals("SYSTEM", preferenceManager.getThemeModeAsync())
    }

    /**
     * #150: the Activity's instance drives the theme, the Settings screen has its own. A change
     * made through one must reach the other without restarting the app.
     */
    @Test
    fun themeChangeInOneInstanceReachesAnother() = runTest(testDispatcher) {
        val activityInstance = SettingsViewModel(preferenceManager, ioDispatcher = testDispatcher)
        advanceUntilIdle()
        assertEquals(AppThemeMode.DARK, activityInstance.themeMode.value)
        assertFalse(activityInstance.dynamicColor.value)

        viewModel.setThemeMode(AppThemeMode.LIGHT).join()
        viewModel.setDynamicColor(true).join()

        awaitCondition { activityInstance.themeMode.value == AppThemeMode.LIGHT && activityInstance.dynamicColor.value }
        assertEquals(AppThemeMode.LIGHT, activityInstance.themeMode.value)
        assertTrue(activityInstance.dynamicColor.value)
    }

    @Test
    fun parseThemeMode_fallsBackToDarkOnUnknownValue() {
        assertEquals(AppThemeMode.LIGHT, SettingsViewModel.parseThemeMode(" light "))
        assertEquals(AppThemeMode.DARK, SettingsViewModel.parseThemeMode("bogus"))
    }

    /** DataStore emits from its own thread: pump the test dispatcher until [condition] holds. */
    private fun kotlinx.coroutines.test.TestScope.awaitCondition(condition: () -> Boolean) {
        repeat(100) {
            testScheduler.advanceUntilIdle()
            if (condition()) return
            Thread.sleep(20)
        }
        testScheduler.advanceUntilIdle()
    }

    @Test
    fun testDynamicColorPersistence() = runTest(testDispatcher) {
        assertFalse(viewModel.dynamicColor.value)

        viewModel.setDynamicColor(true).join()
        advanceUntilIdle()
        assertTrue(viewModel.dynamicColor.value)
        assertTrue(preferenceManager.dynamicColorFlow.first())
        assertTrue(preferenceManager.isDynamicColorEnabledAsync())

        viewModel.setDynamicColor(false).join()
        advanceUntilIdle()
        assertFalse(viewModel.dynamicColor.value)
        assertFalse(preferenceManager.dynamicColorFlow.first())
        assertFalse(preferenceManager.isDynamicColorEnabledAsync())
    }

    /** The Activity's instance hides the ratings, the Settings screen's one toggles them. */
    @Test
    fun hideCommunityRatings_persistsAndReachesOtherInstance() = runTest(testDispatcher) {
        val activityInstance = SettingsViewModel(preferenceManager, ioDispatcher = testDispatcher)
        awaitCondition { !activityInstance.hideCommunityRatings.value }
        assertFalse(activityInstance.hideCommunityRatings.value)

        viewModel.setHideCommunityRatings(true).join()

        awaitCondition { activityInstance.hideCommunityRatings.value }
        assertTrue(activityInstance.hideCommunityRatings.value)
        assertTrue(preferenceManager.hideCommunityRatingsFlow.first())
    }

    @Test
    fun testTmdbApiKeyPersistence() = runTest(testDispatcher) {
        assertEquals("", viewModel.tmdbApiKey.value)

        viewModel.setTmdbApiKey("test_key_123").join()
        advanceUntilIdle()
        assertEquals("test_key_123", viewModel.tmdbApiKey.value)
        assertEquals("test_key_123", preferenceManager.tmdbApiKeyFlow.first())
        assertEquals("test_key_123", preferenceManager.getTmdbApiKeyAsync())
    }

    // #158: the file is read off the UI thread with a size cap, and the outcome is
    // exposed as state instead of Toasts fired from a composition-scoped coroutine.
    @Test
    fun importBackupFrom_rejectsOversizedFile() = runTest(testDispatcher) {
        val tooBig = ByteArray(SettingsViewModel.MAX_IMPORT_BYTES + 1)

        viewModel.importBackupFrom { ByteArrayInputStream(tooBig) }.join()

        assertEquals(BackupResult.FileTooLarge, viewModel.backupResult.value)
        assertFalse(viewModel.backupInProgress.value)
        viewModel.onBackupResultShown()
        assertNull(viewModel.backupResult.value)
    }

    @Test
    fun importBackupFrom_reportsFailureWhenFileCannotBeOpened() = runTest(testDispatcher) {
        viewModel.importBackupFrom { null }.join()

        assertTrue(viewModel.backupResult.value is BackupResult.ImportFailed)
    }

    @Test
    fun exportBackup_reportsFailureWithoutRepository() = runTest(testDispatcher) {
        val out = ByteArrayOutputStream()

        viewModel.exportBackup(BackupFormat.JSON) { out }.join()

        assertTrue(viewModel.backupResult.value is BackupResult.ExportFailed)
        assertEquals(0, out.size())
    }

    @Test
    fun readBoundedUtf8_readsUpToLimitAndRejectsBeyond() {
        val text = "Amélie,FILM"
        val bytes = text.toByteArray(Charsets.UTF_8)

        assertEquals(text, readBoundedUtf8(ByteArrayInputStream(bytes), bytes.size))
        assertThrows(BackupFileTooLargeException::class.java) {
            readBoundedUtf8(ByteArrayInputStream(bytes), bytes.size - 1)
        }
    }
}
