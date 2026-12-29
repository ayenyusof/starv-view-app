package com.example.starvcompanion.glasses

import com.example.starvcompanion.settings.tr

/**
 * Снимок состояния очков StarV View (modelId 1002).
 *
 * Поля сгруппированы по смыслу так же, как команды HID-слоя оригинального
 * приложения (sv_hid_get_* / sv_hid_set_*), чтобы будущий реальный транспорт
 * ложился на модель без изменений.
 */
data class GlassesState(
    /** USB-C подключён (DP alt mode + HID). */
    val connected: Boolean = false,
    val deviceName: String = "STARV View",
    val modelId: String = "1002",

    // ── Дисплей (sv_hid_set_both_brightness / set_2D3D_state / switch_display_style_mode)
    /** Яркость, 0..100 (протокол очков — только общий уровень на оба глаза). */
    val brightnessLeft: Int = 60,
    val brightnessRight: Int = 60,
    val pictureMode: PictureMode = PictureMode.PRO,
    /** 3D (SBS) режим дисплея. */
    val stereo3d: Boolean = false,

    // ── AR Space / 3DoF
    val arSpaceActive: Boolean = false,
    /** LOCKED — экран закреплён в пространстве (3DoF), FOLLOW — следует за головой (0DoF). */
    val dofMode: DofMode = DofMode.LOCKED,
    /** Точка взгляда откалибрована (последний рецентр). */
    val viewPointOk: Boolean = true,

    // ── Питание/сон (sv_hid_set_sleep / set_sleep_timeout)
    /** Таймаут авто-сна при снятых очках, секунды. */
    val sleepTimeoutSec: Int = 30,
    /** Глубокий сон отключён (= выставлен максимальный таймаут). */
    val deepSleepDisabled: Boolean = false,
    /** Неглубокий сон отключён (= выставлен максимальный таймаут). */
    val shallowSleepDisabled: Boolean = false,
    /** Очки надеты (proximity-сенсор). */
    val worn: Boolean = true,

    // ── Телеметрия устройства
    val deviceInfo: DeviceInfo = DeviceInfo(),
    /** Счётчик пакетов IMU — «живость» телеметрии. */
    val imuTick: Int = 0,
    /** Последние события тачпада/действий (для «консоли» на экране тачпада). */
    val eventLog: List<String> = emptyList(),
)

enum class PictureMode(val label: String) {
    DIM("Dim"), MOVIE("Movie"), PRO("Pro"),
}

enum class DofMode(private val original: String) {
    LOCKED("Закреплён"),
    FOLLOW("Следит");

    val label: String get() = when (original) {
        "Закреплён" -> tr("Закреплён", "Anchored", "Ditetapkan")
        "Следит" -> tr("Следит", "Follow", "Ikut")
        else -> original
    }
}

data class DeviceInfo(
    val sn: String = "SVW24-0142-88F1",
    /** svHidGetModel — модель (1002 и т.п.). */
    val model: String = "1002",
    val mcuAppVersion: String = "2.40.51",
    val mcuBootVersion: String = "1.8.3",
    val aiDspVersion: String = "0.9.7",
    /** Дисплейная панель (в оригинале — чип 7911). */
    val panel: String = "Sony microOLED ×2 · 7911",
    val refreshRates: String = "60 / 120 Hz",
    val imuFrequencyHz: Int = 400,
    /** svHidGetShallowSleepTime — неглубокий сон, с. */
    val shallowSleepSec: Int = 0,
    /** svHidGetDuty — текущая скважность панели. */
    val duty: Int = -1,
    /** svHidGetActivateState — активационный статус прошивки. */
    val activateState: Int = -1,
    /** svHidGet7911CurrentResolution — текущее разрешение панели. */
    val resolution: Int = -1,
    /** svHidGetCalibrationData — заводская калибровка (обрезанная). */
    val calibration: String = "",
)
