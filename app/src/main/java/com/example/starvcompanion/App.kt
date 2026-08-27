package com.example.starvcompanion

import android.app.Application
import com.example.starvcompanion.glasses.GlassesServiceHolder
import com.example.starvcompanion.settings.AppSettings

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        AppSettings.init(this)
        // Общий HID-транспорт для UI и плиток быстрой настройки
        GlassesServiceHolder.init(this)
    }
}
