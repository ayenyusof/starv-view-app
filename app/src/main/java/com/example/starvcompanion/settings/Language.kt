package com.example.starvcompanion.settings

fun tr(ru: String, en: String, ms: String): String = when (AppSettings.language) {
    "ru" -> ru
    "ms" -> ms
    else -> en
}
