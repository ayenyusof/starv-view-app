package com.example.starvcompanion.glasses

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Тонкая обёртка над транспортом. UI дергает только её.
 *
 * Транспорт один на весь процесс (GlassesServiceHolder) — им же
 * пользуются плитки быстрой настройки из шторки уведомлений, поэтому
 * яркость/режимы, сменённые из шторки, сразу видны в UI и наоборот.
 */
class GlassesViewModel(app: Application) : AndroidViewModel(app) {

    private val usbTransport: UsbGlassesTransport =
        GlassesServiceHolder.transport ?: UsbGlassesTransport(app, viewModelScope).also {
            GlassesServiceHolder.injectForFallback(it)
        }

    /** Нативный HID-слой доступен (libsv_hid_wrapper.so загрузился). */
    val hidAvailable: Boolean = runCatching {
        Class.forName("com.xjmz.openxr.usb.hid.SvHidWrapper")
        System.loadLibrary("sv_hid_wrapper")
        true
    }.getOrDefault(false)

    /**
     * Системный XR-рантайм Meizu/Flyme доступен. Без него 3DoF и AR Space
     * невозможны — рендер идёт на стороне телефона (DOFCtrlBinder/RuntimeCtrl).
     */
    val xrRuntimeAvailable: Boolean = XrRuntimeBridge.runtimeAvailable

    private val _state = MutableStateFlow(GlassesState())
    val state: StateFlow<GlassesState> = _state

    private var stateJob: Job? = null

    init {
        observeActive()
    }

    private fun observeActive() {
        stateJob?.cancel()
        stateJob = viewModelScope.launch {
            usbTransport.state.collect { _state.value = it }
        }
    }

    override fun onCleared() {
        // Транспорт process-wide: не закрываем, только перестаём слушать
        stateJob?.cancel()
    }

    fun connect() = viewModelScope.launch { usbTransport.connect() }

    /** Обновить статус подключения и бейджи (кнопка «Обновить»). */
    fun refreshStatus() = viewModelScope.launch { usbTransport.refreshStatus() }

    fun setBothBrightness(value: Int) =
        viewModelScope.launch { usbTransport.setBothBrightness(value) }

    fun set3D(enabled: Boolean) =
        viewModelScope.launch { usbTransport.set3DEnabled(enabled) }

    fun setPictureMode(mode: PictureMode) =
        viewModelScope.launch { usbTransport.setPictureMode(mode) }

    /** Переименовать очки. Возвращает успех через callback (для UI-тоста). */
    fun setDeviceName(name: String, onResult: (Boolean) -> Unit = {}) =
        viewModelScope.launch { onResult(usbTransport.setDeviceName(name)) }

    /** Перечитать паспорт устройства с очков (например, при открытии экрана). */
    fun refreshDeviceInfo() =
        viewModelScope.launch { usbTransport.refreshDeviceInfo() }

    fun resetViewPoint() = viewModelScope.launch { usbTransport.resetViewPoint() }
    fun setDofMode(mode: DofMode) = viewModelScope.launch { usbTransport.setDofMode(mode) }

    fun toggleArSpace() = viewModelScope.launch {
        if (usbTransport.state.value.arSpaceActive) usbTransport.exitArSpace()
        else usbTransport.enterArSpace()
    }

    fun setSleepTimeout(seconds: Int) =
        viewModelScope.launch { usbTransport.setSleepTimeout(seconds) }

    fun setDeepSleepEnabled(enabled: Boolean) =
        viewModelScope.launch { usbTransport.setDeepSleepEnabled(enabled) }

    fun setShallowSleepEnabled(enabled: Boolean) =
        viewModelScope.launch { usbTransport.setShallowSleepEnabled(enabled) }

    fun setShallowSleepTimeout(seconds: Int) =
        viewModelScope.launch { usbTransport.setShallowSleepTimeout(seconds) }

    fun sendGesture(gesture: Gesture) =
        viewModelScope.launch { usbTransport.sendGesture(gesture) }
}
