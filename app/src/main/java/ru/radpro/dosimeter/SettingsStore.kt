package ru.radpro.dosimeter

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AppSettings(
    val coef: Double = 152.52,
    val threshold: Double = 0.5,
    val alarmEnabled: Boolean = true,
    val vibrate: Boolean = true,
    val sound: Boolean = true,
    val pollSec: Int = 1,
    val language: String = "ru",
)

class SettingsStore(ctx: Context) {
    private val sp = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _flow = MutableStateFlow(load())
    val flow: StateFlow<AppSettings> = _flow.asStateFlow()

    private fun load(): AppSettings {
        val d = AppSettings()
        return AppSettings(
            coef = sp.getString("coef", null)?.toDoubleOrNull() ?: d.coef,
            threshold = sp.getString("threshold", null)?.toDoubleOrNull() ?: d.threshold,
            alarmEnabled = sp.getBoolean("alarmEnabled", d.alarmEnabled),
            vibrate = sp.getBoolean("vibrate", d.vibrate),
            sound = sp.getBoolean("sound", d.sound),
            pollSec = sp.getInt("pollSec", d.pollSec),
            language = sp.getString("language", d.language) ?: d.language,
        )
    }

    fun update(block: (AppSettings) -> AppSettings) {
        val s = block(_flow.value)
        sp.edit()
            .putString("coef", s.coef.toString())
            .putString("threshold", s.threshold.toString())
            .putBoolean("alarmEnabled", s.alarmEnabled)
            .putBoolean("vibrate", s.vibrate)
            .putBoolean("sound", s.sound)
            .putInt("pollSec", s.pollSec)
            .putString("language", s.language)
            .apply()
        _flow.value = s
    }
}