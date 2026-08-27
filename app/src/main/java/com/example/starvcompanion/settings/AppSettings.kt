package com.example.starvcompanion.settings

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

    @Volatile
    private var stored: SharedPreferences? = null

    private val _themeMode = MutableStateFlow(ThemeMode.SYSTEM)
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    fun init(context: Context) {
        if (stored != null) return
        stored = context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        _themeMode.value = stored?.getString(KEY_THEME, null)
            ?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
            ?: ThemeMode.SYSTEM
    }

    fun setThemeMode(mode: ThemeMode) {
        _themeMode.value = mode
        stored?.edit()?.putString(KEY_THEME, mode.name)?.apply()
    }
}
