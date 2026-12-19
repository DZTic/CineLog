package com.example.util

import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat

/**
 * Per-app language, through AppCompat (#152): on Android 13+ it uses the system's per-app
 * language (also shown in the system's "App languages" settings); on older versions AppCompat
 * stores the choice (autoStoreLocales in the manifest), applies it at every start and
 * recreates the open activities when it changes.
 */
object LocaleHelper {
    const val LANG_SYSTEM = "system"
    const val LANG_FR = "fr"
    const val LANG_EN = "en"

    fun applyLanguage(languageCode: String) {
        val locales = if (languageCode == LANG_SYSTEM || languageCode.isBlank()) {
            LocaleListCompat.getEmptyLocaleList()
        } else {
            LocaleListCompat.forLanguageTags(languageCode)
        }
        AppCompatDelegate.setApplicationLocales(locales)
    }

    /** The language chosen in the app (or in the system's per-app settings), [LANG_SYSTEM] if none. */
    fun currentLanguage(): String =
        when (AppCompatDelegate.getApplicationLocales()[0]?.language) {
            LANG_FR -> LANG_FR
            LANG_EN -> LANG_EN
            else -> LANG_SYSTEM
        }
}
