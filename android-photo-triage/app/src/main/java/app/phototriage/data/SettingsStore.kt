package app.phototriage.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AppSettings(
    val onboarded: Boolean = false,
    /** Epoch seconds. Images with DATE_ADDED >= this are in the daily review. */
    val baselineStartSec: Long = 0L,
    val reminderEnabled: Boolean = false,
    val reminderHour: Int = 20,
    val reminderMinute: Int = 0,
    /** "" = system language; otherwise a BCP-47 tag. Mirrors the AppCompat per-app language. */
    val languageTag: String = "",
)

/** Small settings store on SharedPreferences, exposed as a StateFlow. */
class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(read())
    val state: StateFlow<AppSettings> = _state.asStateFlow()

    val current: AppSettings get() = _state.value

    @Synchronized
    fun update(transform: (AppSettings) -> AppSettings) {
        val next = transform(_state.value)
        write(next)
        _state.value = next
    }

    private fun read() = AppSettings(
        onboarded = prefs.getBoolean("onboarded", false),
        baselineStartSec = prefs.getLong("baselineStartSec", 0L),
        reminderEnabled = prefs.getBoolean("reminderEnabled", false),
        reminderHour = prefs.getInt("reminderHour", 20),
        reminderMinute = prefs.getInt("reminderMinute", 0),
        languageTag = prefs.getString("languageTag", "") ?: "",
    )

    private fun write(s: AppSettings) {
        prefs.edit()
            .putBoolean("onboarded", s.onboarded)
            .putLong("baselineStartSec", s.baselineStartSec)
            .putBoolean("reminderEnabled", s.reminderEnabled)
            .putInt("reminderHour", s.reminderHour)
            .putInt("reminderMinute", s.reminderMinute)
            .putString("languageTag", s.languageTag)
            .apply()
    }
}
