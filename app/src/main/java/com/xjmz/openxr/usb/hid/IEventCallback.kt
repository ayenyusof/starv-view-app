package com.xjmz.openxr.usb.hid

/**
 * Ровно тот же интерфейс, что в оригинальном MYVU AR (jadx: classes5.dex).
 * Native-слой libsv_hid_wrapper.so зовёт эти методы по имени через JNI —
 * имена и сигнатуры менять нельзя.
 */
interface IEventCallback {
    /** onHidExit — канал HID закрылся. */
    fun a()

    fun on7911StatusChanged(p0: Int, p1: Int, p2: Int)

    fun onBrightnessChanged(brightness: Int)

    fun onHidChannelConnectionStatusChanged(status: Int)

    fun onKeyEvent(key: Int, action: Int)

    fun onLog(log: String)

    fun onUpgradeProgressChanged(cur: Int, total: Int, type: Int, state: Int)

    fun onWearingStatusChanged(wearing: Boolean)
}
