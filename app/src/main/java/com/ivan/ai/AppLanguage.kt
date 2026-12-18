package com.ivan.ai

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/**
 * Stores the user's interface language and supplies a locale-aware context.
 * Russian remains the default; only the UI language changes, not chat content.
 */
object AppLanguage {
    private const val PREFERENCES = "ivan_app_settings"
    private const val KEY_LANGUAGE = "language"
    private const val DEFAULT_LANGUAGE = "ru"

    fun current(context: Context): String =
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .getString(KEY_LANGUAGE, DEFAULT_LANGUAGE)
            ?.takeIf { it == "en" || it == "ru" }
            ?: DEFAULT_LANGUAGE

    fun setLanguage(context: Context, language: String): Boolean {
        val normalized = if (language == "en") "en" else "ru"
        if (current(context) == normalized) return false
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LANGUAGE, normalized)
            .apply()
        return true
    }

    fun wrap(context: Context): Context {
        val locale = Locale.forLanguageTag(current(context))
        Locale.setDefault(locale)
        val configuration = Configuration(context.resources.configuration)
        configuration.setLocale(locale)
        configuration.setLayoutDirection(locale)
        return context.createConfigurationContext(configuration)
    }
}
