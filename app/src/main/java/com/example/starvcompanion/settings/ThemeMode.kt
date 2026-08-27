package com.example.starvcompanion.settings

/** Режим темы приложения. */
enum class ThemeMode(val label: String) {
    /** Как в системе (светлая/тёмная по настройке телефона). */
    SYSTEM("Системная"),

    /** Monet от системы: обои/акцент телефона (Android 12+, иначе фолбэк). */
    LIGHT("Светлая"),
    DARK("Тёмная"),
    AMOLED("AMOLED-чёрная"),
}
