package com.example.starvcompanion.settings

/** Режим темы приложения. */
enum class ThemeMode(private val original: String) {
    /** Как в системе (светлая/тёмная по настройке телефона). */
    SYSTEM("Системная"),

    /** Monet от системы: обои/акцент телефона (Android 12+, иначе фолбэк). */
    LIGHT("Светлая"),
    DARK("Тёмная"),
    AMOLED("AMOLED-чёрная");

    val label: String get() = when (original) {
        "Системная" -> tr("Системная", "System", "Sistem")
        "Светлая" -> tr("Светлая", "Light", "Cerah")
        "Тёмная" -> tr("Тёмная", "Dark", "Gelap")
        "AMOLED-чёрная" -> tr("AMOLED-чёрная", "AMOLED", "AMOLED")
        else -> original
    }
}
