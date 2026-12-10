package app.phototriage.locale

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import app.phototriage.data.SettingsStore

enum class AppLanguage(val tag: String) {
    SYSTEM(""), TURKISH("tr"), GERMAN("de"), ENGLISH("en");

    companion object {
        fun fromTag(tag: String?): AppLanguage =
            entries.firstOrNull { it != SYSTEM && it.tag == tag?.substringBefore('-')?.lowercase() } ?: SYSTEM
    }
}

object LanguageManager {
    /** Current in-app choice. Empty app locales mean "follow the phone". */
    fun current(): AppLanguage {
        val locales = AppCompatDelegate.getApplicationLocales()
        return if (locales.isEmpty) AppLanguage.SYSTEM else AppLanguage.fromTag(locales[0]?.language)
    }

    /**
     * Applies the language immediately (activities are recreated) and keeps it for later starts:
     * the system stores it on Android 13+, AppCompat's autoStoreLocales on Android 11–12.
     */
    fun apply(context: Context, language: AppLanguage, settings: SettingsStore) {
        settings.update { it.copy(languageTag = language.tag) }
        if (language == AppLanguage.SYSTEM && Build.VERSION.SDK_INT < 33) {
            // Android 11–12: AppCompat left the previous app language in the process defaults.
            // Reset them to the phone's languages so "System language" really follows the phone.
            val system = Resources.getSystem().configuration.locales
            LocaleList.setDefault(system)
            val res = context.applicationContext.resources
            val config = Configuration(res.configuration).apply { setLocales(system) }
            @Suppress("DEPRECATION")
            res.updateConfiguration(config, res.displayMetrics)
        }
        val list = if (language == AppLanguage.SYSTEM) LocaleListCompat.getEmptyLocaleList()
        else LocaleListCompat.forLanguageTags(language.tag)
        AppCompatDelegate.setApplicationLocales(list)
    }

    /** A context in the app language, for work outside activities (notifications). */
    fun localizedContext(context: Context, settings: SettingsStore): Context {
        val locales: LocaleList = if (Build.VERSION.SDK_INT >= 33) {
            context.getSystemService(LocaleManager::class.java).applicationLocales
        } else {
            LocaleList.forLanguageTags(settings.current.languageTag)
        }
        if (locales.isEmpty) return context
        val config = Configuration(context.resources.configuration)
        config.setLocales(locales)
        return context.createConfigurationContext(config)
    }
}
