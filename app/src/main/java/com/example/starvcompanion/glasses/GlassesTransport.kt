package com.example.starvcompanion.glasses

import com.example.starvcompanion.settings.tr

import kotlinx.coroutines.flow.StateFlow

/**
 * Аппаратный уровень очков. Методы названы по JNI-командам оригинального
 * SDK (libsv_hid.so, com.xjmz.glasses), чтобы будущая USB-HID реализация
 * подставлялась один-в-один.
 */
interface GlassesTransport {
    /** Текущее состояние очков. */
    val state: StateFlow<GlassesState>

    /** USB: подключиться / отключиться (sv_hid_init / sv_hid_destroy). */
    suspend fun connect()
    suspend fun disconnect()

    /**
     * sv_hid_set_both_brightness — яркость обоих глаз разом. Раздельной
     * установки L/R в протоколе очков нет (как и в оригинальном MYVU AR).
     */
    suspend fun setBothBrightness(value: Int)

    /** sv_hid_set_2D3D_state. */
    suspend fun set3DEnabled(enabled: Boolean)

    /** sv_hid_switch_display_style_mode — Dim / Movie / Pro. */
    suspend fun setPictureMode(mode: PictureMode)

    /** sv_hid_set_device_name — имя очков (показывается в системе). */
    suspend fun setDeviceName(name: String): Boolean

    /** Перечитать паспорт устройства (SN, версии, калибровка…). */
    suspend fun refreshDeviceInfo()

    /** Обновить статус подключения и текущие значения с очков. */
    suspend fun refreshStatus()

    /** sv_hid_imu_screen_rotation — рецентр виртуального экрана. */
    suspend fun resetViewPoint()

    /** Режим AR Space: LOCKED (3DoF) или FOLLOW (0DoF). */
    suspend fun setDofMode(mode: DofMode)

    suspend fun enterArSpace()
    suspend fun exitArSpace()

    /** sv_hid_set_sleep_timeout — таймаут авто-сна, секунды. */
    suspend fun setSleepTimeout(seconds: Int)

    /** Включить/«отключить» глубокий сон (максимальный таймаут). */
    suspend fun setDeepSleepEnabled(enabled: Boolean)

    /** Включить/«отключить» неглубокий сон (максимальный таймаут). */
    suspend fun setShallowSleepEnabled(enabled: Boolean)

    /** sv_hid_set_shallow_sleep_time — таймаут неглубокого сна, секунды. */
    suspend fun setShallowSleepTimeout(seconds: Int)

    /**
     * TouchPadProxy.touchDown/Move/Up + распознавание жестов
     * (tap / double-tap / long-press / swipe) — как в оригинале.
     */
    suspend fun sendGesture(gesture: Gesture)
}

/** Жесты тачпада — набор из оригинального приложения. */
enum class Gesture(private val original: String) {
    TAP("TAP · OK"),
    DOUBLE_TAP("DOUBLE TAP · Назад"),
    LONG_PRESS("LONG PRESS · Рабочий стол"),
    SWIPE_LEFT("SWIPE ← · Переключить"),
    SWIPE_RIGHT("SWIPE → · Переключить"),
    SWIPE_UP("SWIPE ↑ · Переключить"),
    SWIPE_DOWN("SWIPE ↓ · Переключить");

    val display: String get() = when (original) {
        "DOUBLE TAP · Назад" -> tr("DOUBLE TAP · Назад", "DOUBLE TAP · Back", "KETIK DUA KALI · Kembali")
        "LONG PRESS · Рабочий стол" -> tr("LONG PRESS · Рабочий стол", "LONG PRESS · Desktop", "TEKAN LAMA · Desktop")
        "SWIPE ← · Переключить" -> tr("SWIPE ← · Переключить", "SWIPE ← · Switch", "LERET ← · Tukar")
        "SWIPE → · Переключить" -> tr("SWIPE → · Переключить", "SWIPE → · Switch", "LERET → · Tukar")
        "SWIPE ↑ · Переключить" -> tr("SWIPE ↑ · Переключить", "SWIPE ↑ · Switch", "LERET ↑ · Tukar")
        "SWIPE ↓ · Переключить" -> tr("SWIPE ↓ · Переключить", "SWIPE ↓ · Switch", "LERET ↓ · Tukar")
        "TAP · OK" -> tr("TAP · OK", "TAP · OK", "KETIK · OK")
        else -> original
    }
}
