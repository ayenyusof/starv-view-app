package com.example.starvcompanion.settings

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Настройки приложения. Живут отдельно от состояния очков —
 * переживают перезапуск (SharedPreferences).
 */
object AppSettings {

    private const val PREFS = "app_settings"
    private const val KEY_THEME = "theme_mode"
    private const val KEY_LANGUAGE = "app_language"

    var language by mutableStateOf("en")
        private set

    fun changeLanguage(value: String) {
        require(value in listOf("en", "ms", "ru"))
        language = value
        stored?.edit()?.putString(KEY_LANGUAGE, value)?.apply()
    }

    @Volatile
    private var stored: SharedPreferences? = null

    private val _themeMode = MutableStateFlow(ThemeMode.SYSTEM)
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    fun init(context: Context) {
        if (stored != null) return
        stored = context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        language = stored?.getString(KEY_LANGUAGE, "en")
            ?.takeIf { it in listOf("en", "ms", "ru") } ?: "en"
        _themeMode.value = stored?.getString(KEY_THEME, null)
            ?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
            ?: ThemeMode.SYSTEM
    }

    fun setThemeMode(mode: ThemeMode) {
        _themeMode.value = mode
        stored?.edit()?.putString(KEY_THEME, mode.name)?.apply()
    }
}
