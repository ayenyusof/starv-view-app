package com.example.starvcompanion.glasses

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Process-wide держатель HID-транспорта. Нужен, чтобы плитка быстрой
 * настройки (шторка) работала с той же сессией очков, что и UI, —
 * даже когда Activity убита. Инициализируется в App.onCreate().
 */
object GlassesServiceHolder {

    private var scope: CoroutineScope? = null

    @Volatile
    var transport: UsbGlassesTransport? = null
        private set

    fun init(context: Context) {
        if (transport != null) return
        synchronized(this) {
            if (transport != null) return
            val s = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
            scope = s
            transport = UsbGlassesTransport(context.applicationContext, s).also {
                it.attach()
            }
        }
    }

    /** Запасной вариант, если ViewModel создалась раньше App (unit-тесты и т.п.). */
    fun injectForFallback(t: UsbGlassesTransport) {
        synchronized(this) {
            if (transport == null) transport = t
        }
    }
}
