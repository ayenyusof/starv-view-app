@file:Suppress("unused", "ClassName")

package com.xjmz.openxr.usb.hid

import android.util.Log
import androidx.annotation.Keep
import java.util.Queue
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * JNI-обёртка над libsv_hid.so (через libsv_hid_wrapper.so), восстановлена
 * 1-в-1 с декомпиляции MYVU AR v2.40.51 (com.xjmz.openxr.usb.hid.SvHidWrapper).
 *
 * Native-регистрация идёт по имени класса и метода, поэтому пакет, имя класса
 * и все сигнатуры обязаны совпадать с оригиналом. Методы с префиксами
 * on… / notify… вызываются из native-кода (в т.ч. из HID-потока чтения).
 *
 * Контракт подключения (по HidManager.java оригинала):
 *   UsbManager.openDevice() → connection.fileDescriptor
 *   → ParcelFileDescriptor.fromFd(fd) → svHidInit(pfd.getFd(), vid == 13080)
 *   → при результате 0: svHidStart() → svHidGetSn()/svHidGetModel()/…
 *
 * svHidInit(fd, isVendor13080): протокол VendorID 13080 (последние прошивки)
 * отличается от 10821.
 */
@Keep
class SvHidWrapper {

    private val mEventCallbacks: Queue<IEventCallback> = ConcurrentLinkedQueue()

    init {
        // Как static{} оригинала: библиотека грузится до первого
        // native-вызова (init() ниже в этом же блоке).
        System.loadLibrary("sv_hid_wrapper")
        // native init(): готовит внутренние структуры до открытия устройства
        init()
    }

    // ────────────────────────── native API ──────────────────────────

    /** Подготовка враппера. Вызывается из init-блока. */
    external fun init()

    /** Открыть HID-канал по fd USB-устройства. 0 = успех. */
    external fun svHidInit(fd: Int): Int

    /** То же с указанием протокола VendorID 13080. 0 = успех. */
    external fun svHidInit(fd: Int, isVendor13080: Boolean): Int

    /** Запустить поток чтения HID-отчётов. Вызывать после успешного svHidInit. */
    external fun svHidStart(): Int

    /** Закрыть канал. Аргумент — тот же fd, что был в svHidInit. */
    external fun svHidDestroy(fd: Int): Int

    // ── setters ──
    external fun svHidSetBrightness(brightness: Int): Int
    external fun svHidSet2D3DState(state: Int): Int          // 1 = 2D, 2 = 3D
    external fun svHidSwitchDisplayStyleMode(mode: Int): Int
    external fun svHidSetSleepTime(seconds: Int): Int
    external fun svHidSetShallowSleepTime(seconds: Int): Int
    external fun svHidSetSleepType(type: Int): Int
    external fun svHidSetDeviceName(name: String): Int
    external fun svHidSetFirmwareFilepath(path: String, type: Int): Int
    external fun svHidSetImuFrequency(hz: Int): Int
    external fun svHidSetImu(state: Int): Int
    external fun svHidSetImuConfig(config: Int): Int
    external fun svHidSetMagSensor(state: Int): Int
    external fun svHidSetDuty(duty: Int): Int
    external fun svHidSetLogTrigger(trigger: Int): Int
    external fun svHidLongPressReact(mode: Int): Int
    external fun svHidLongPressWakeUpVoiceAssistant(mode: Int): Int
    external fun svHidOpenHidData(open: Int): Int
    external fun svHidRestartUpgrade(): Int
    external fun svHidEraseData(): Int
    external fun svHidSendCalibrationDataToImu(data: String): Int

    // ── getters ──
    external fun svHidGetSn(): String?
    external fun svHidGetModel(): String?
    external fun svHidGetDeviceName(): String?
    external fun svHidGetMCUAPPVersion(): String?
    external fun svHidGetMCUBootVersion(): String?
    external fun svHidGetAIDspVersion(): String?
    external fun svHidGetDisplayChipVersion(): String?
    external fun svHidGetCalibrationData(): String?
    external fun svHidGetBrightnessLevel(): Int
    external fun svHidGet2D3DState(): Int
    external fun svHidGetDisplayStyleMode(): Int
    external fun svHidGetSleepTime(): Int
    external fun svHidGetShallowSleepTime(): Int
    external fun svHidGetSleepType(): Int
    external fun svHidGetImuFrequency(): Int
    external fun svHidGetWearGlassesInfo(): Int
    external fun svHidGet7911Status(status: IntArray): Int
    external fun svHidGet7911CurrentResolution(): Int
    external fun svHidGetDuty(): Int
    external fun svHidGetActivateState(): Int

    // ──────────────── колбэки, вызываемые из native ────────────────

    fun notifyChannelConnectionStatusChanged(status: Int) {
        for (cb in mEventCallbacks) cb.onHidChannelConnectionStatusChanged(status)
    }

    fun on7911StatusChanged(p0: Int, p1: Int, p2: Int) {
        for (cb in mEventCallbacks) cb.on7911StatusChanged(p0, p1, p2)
    }

    fun onBrightnessChanged(brightness: Int) {
        for (cb in mEventCallbacks) cb.onBrightnessChanged(brightness)
    }

    /** HID-канал закрылся (вынули кабель / ошибка). */
    fun onHidExit() {
        for (cb in mEventCallbacks) cb.a()
    }

    fun onKeyEvent(key: Int, action: Int) {
        for (cb in mEventCallbacks) cb.onKeyEvent(key, action)
    }

    fun onLog(log: String) {
        Log.d(TAG, "[Glasses] log: $log")
        for (cb in mEventCallbacks) cb.onLog(log)
    }

    fun onUpgradeProgressChanged(cur: Int, total: Int, type: Int, state: Int) {
        for (cb in mEventCallbacks) cb.onUpgradeProgressChanged(cur, total, type, state)
    }

    fun onWearingStatusChanged(wearing: Boolean) {
        for (cb in mEventCallbacks) cb.onWearingStatusChanged(wearing)
    }

    fun registerEventCallback(callback: IEventCallback) {
        mEventCallbacks.add(callback)
    }

    fun unregisterEventCallback(callback: IEventCallback) {
        mEventCallbacks.remove(callback)
    }

    private companion object {
        const val TAG = "SvHidWrapper"
    }
}
