package com.usbanywhere.data

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.LocaleList
import java.util.Locale

/**
 * UI language handling: the app follows the system language by default and offers
 * a single toggle between English and the system language.
 *
 * Supported UI languages (res/values-*): en, es, zh-CN, ja, ko, de, fr, pt, hi, ar (RTL),
 * ru, it, id, tr, pl. Any other system language falls back to English resources.
 */
object AppLanguage {

    private const val PREFS_NAME = "snakeusbip_preferences"
    const val KEY_FORCE_ENGLISH = "pref_force_english"

    val SUPPORTED: List<String> = listOf(
        "es", "en", "zh-CN", "ja", "ko", "de", "fr", "pt", "hi", "ar", "ru", "it", "id", "tr", "pl"
    )

    private val RTL = setOf("ar")

    /** Maps a BCP-47 tag (or legacy Android code) to a supported language, or "" if unsupported. */
    fun normalize(tag: String?): String {
        if (tag.isNullOrBlank()) return ""
        val t = tag.trim().replace('_', '-').lowercase(Locale.ROOT)
        val primary = t.substringBefore('-')
        return when (primary) {
            "zh" -> "zh-CN"
            "in" -> "id"
            else -> SUPPORTED.firstOrNull { it.lowercase(Locale.ROOT) == primary } ?: ""
        }
    }

    /** Language the UI will show for the given toggle state and system tag. */
    fun effectiveLanguage(forceEnglish: Boolean, systemTag: String?): String {
        if (forceEnglish) return "en"
        return normalize(systemTag).ifEmpty { "en" }
    }

    fun isRightToLeft(language: String): Boolean = normalize(language) in RTL

    /** Short badge for the toggle button, e.g. "🌐 ES". */
    fun badge(language: String): String =
        "🌐 " + normalize(language).ifEmpty { "en" }.substringBefore('-').uppercase(Locale.ROOT)

    fun systemLocale(): Locale = Resources.getSystem().configuration.locales[0] ?: Locale.ENGLISH

    fun systemLanguage(): String = normalize(systemLocale().toLanguageTag()).ifEmpty { "en" }

    fun isForceEnglish(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getBoolean(KEY_FORCE_ENGLISH, false)

    fun currentLanguage(context: Context): String =
        effectiveLanguage(isForceEnglish(context), systemLocale().toLanguageTag())

    /** Wraps a base context so its resources use English when the override is on. */
    fun wrap(base: Context): Context {
        if (!isForceEnglish(base)) return base
        val config = Configuration(base.resources.configuration)
        config.setLocales(LocaleList(Locale.ENGLISH))
        return base.createConfigurationContext(config)
    }

    /**
     * Applies the current choice to the application resources too, so ViewModels and
     * services that read strings from the application context follow the toggle.
     */
    @Suppress("DEPRECATION")
    fun applyToApplication(context: Context) {
        val app = context.applicationContext
        val locales = if (isForceEnglish(app)) LocaleList(Locale.ENGLISH) else Resources.getSystem().configuration.locales
        val config = Configuration(app.resources.configuration)
        config.setLocales(locales)
        app.resources.updateConfiguration(config, app.resources.displayMetrics)
    }

    /** Switches between English and the system language and recreates the activity. */
    fun toggle(activity: Activity) {
        val prefs = activity.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val next = !prefs.getBoolean(KEY_FORCE_ENGLISH, false)
        prefs.edit().putBoolean(KEY_FORCE_ENGLISH, next).commit()
        applyToApplication(activity)
        activity.recreate()
    }
}
