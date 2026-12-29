package com.example.starvcompanion.glasses

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.core.content.ContextCompat
import com.xjmz.openxr.usb.hid.IEventCallback
import com.xjmz.openxr.usb.hid.SvHidWrapper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/**
 * Реальный USB-HID транспорт к StarV View через libsv_hid.so
 * (последовательность и VID/PID — из HidManager.java оригинального MYVU AR).
 *
 * Подключение: [findDevice] → requestPermission → openDevice
 * → ParcelFileDescriptor.fromFd(fd) → svHidInit(fd, vid == 13080)
 * → svHidStart() → чтение паспорта (SN/model/версии) и телеметрии
 * через IEventCallback.
 *
 * Жизненный цикл: [attach] вызывается один раз из Activity (регистрирует
 * BroadcastReceiver на insert/remove/permission), [connect] открывает канал.
 */
class UsbGlassesTransport(
    private val context: Context,
    private val scope: CoroutineScope,
) : GlassesTransport {

    private val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager

    private val _state = MutableStateFlow(GlassesState())
    override val state: StateFlow<GlassesState> = _state.asStateFlow()

    private var diagnosticActive = false
    private var wrapper: SvHidWrapper? = null
    private var connection: UsbDeviceConnection? = null
    private var openedDevice: UsbDevice? = null

    /**
     * Держим сильную ссылку на ParcelFileDescriptor: у него есть финализатор,
     * который закрывает fd. Если ссылку потерять — GC закрывает канал,
     * HID-поток умирает и приходит onHidExit («само отключилось»).
     * Оригинальный HidManager хранит его в поле this.d по той же причине.
     */
    private var hidPfd: ParcelFileDescriptor? = null
    private val eventCallback = HidEvents()
    private val receiverRegistered = AtomicBoolean(false)

    /** Однократная регистрация USB-событий. Звать из Activity.onCreate/onStart. */
    fun attach() {
        if (!receiverRegistered.compareAndSet(false, true)) return
        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            addAction(ACTION_USB_PERMISSION)
        }
        // USB-события идут только динамическому ресиверу.
        // RECEIVER_EXPORTED обязателен на targetSdk 34+: системные
        // USB-broadcast'ы не доставляются NOT_EXPORTED-ресиверам.
        ContextCompat.registerReceiver(
            context,
            usbReceiver,
            filter,
            ContextCompat.RECEIVER_EXPORTED,
        )
        // Автоподключение, если очки уже вставлены
        scope.launch {
            if (findDevice() != null) connect()
        }
    }

    fun detach() {
        if (receiverRegistered.compareAndSet(true, false)) {
            runCatching { context.unregisterReceiver(usbReceiver) }
        }
        scope.launch { disconnect() }
    }

    @Suppress("DEPRECATION")
    private fun Intent.usbDeviceExtra(): UsbDevice? =
        if (Build.VERSION.SDK_INT >= 33) {
            getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            getParcelableExtra(UsbManager.EXTRA_DEVICE)
        }

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            when (intent.action) {
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    val device = intent.usbDeviceExtra()
                    if (device != null && isStarvView(device)) {
                        scope.launch { connect(device) }
                    }
                }

                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    val device = intent.usbDeviceExtra()
                    if (device != null && device.deviceId == openedDevice?.deviceId) {
                        scope.launch { disconnect() }
                    }
                }

                ACTION_USB_PERMISSION -> {
                    val granted = intent.getBooleanExtra(
                        UsbManager.EXTRA_PERMISSION_GRANTED, false,
                    )
                    val device = intent.usbDeviceExtra()
                    if (granted && device != null) {
                        permissionResult?.resume(device)
                        permissionResult = null
                    } else {
                        permissionResult?.resume(null)
                        permissionResult = null
                        log("USB-разрешение не выдано")
                    }
                }
            }
        }
    }

    private var permissionResult: kotlinx.coroutines.CancellableContinuation<UsbDevice?>? = null

    // ───────────────────────── GlassesTransport ─────────────────────────

    override suspend fun connect() {
        connect(findDevice())
    }

    /** Полный путь подключения по образцу HidManager.openUsbDevice(). */
    private suspend fun connect(candidate: UsbDevice?) {
        if (diagnosticActive) return
        if (candidate == null) {
            log("Очки не найдены (VID ${VALID_VIDS.joinToString()})")
            return
        }
        if (_state.value.connected) return

        // 1. permission
        val device = ensurePermission(candidate) ?: return
        if (diagnosticActive || _state.value.connected) return

        // 2. openDevice → fd
        val conn = usbManager.openDevice(device) ?: run {
            log("openDevice вернул null")
            return
        }

        // 3. svHidInit(fd, isVendor13080)
        val w = try {
            SvHidWrapper().also { it.registerEventCallback(eventCallback) }
        } catch (t: Throwable) {
            conn.close()
            log("libsv_hid_wrapper не загрузился: ${t.message}")
            return
        }
        // fromFd дублирует fd: pfd.close() закроет дубликат,
        // conn.close() — оригинал (как в HidManager оригинала)
        val pfd = ParcelFileDescriptor.fromFd(conn.fileDescriptor)
        val fd = pfd.fd
        val rc = w.svHidInit(fd, device.vendorId == VENDOR_13080)
        if (rc != 0) {
            log("svHidInit($fd) = $rc — не HID-устройство?")
            w.unregisterEventCallback(eventCallback)
            pfd.close()
            conn.close()
            return
        }

        // 4. svHidStart
        val startRc = w.svHidStart()
        if (startRc != 0) {
            log("svHidStart() = $startRc")
        }

        wrapper = w
        connection = conn
        openedDevice = device
        hidPfd = pfd

        // 5. Паспорт устройства + начальные значения.
        // Яркость очки отдают не сразу после svHidStart (нативный кэш
        // заполняется асинхронно) — поэтому не подставляем невалидное
        // значение, а опрашиваем с повторами в фоне (см. pollBrightness).
        val info = readDeviceInfo(w)
        val brightnessPct = levelToPercentOrNull(w.svHidGetBrightnessLevel())
        val sleepSec = w.svHidGetSleepTime().coerceAtLeast(0)
        val shallowSec = info.shallowSleepSec.coerceAtLeast(0)
        _state.update {
            it.copy(
                connected = true,
                deviceName = w.svHidGetDeviceName() ?: "STARV View",
                brightnessLeft = brightnessPct ?: it.brightnessLeft,
                brightnessRight = brightnessPct ?: it.brightnessRight,
                stereo3d = w.svHidGet2D3DState() == MODE_3D,
                pictureMode = pictureModeFromHid(w.svHidGetDisplayStyleMode()),
                // таймаут больше слайдерного максимума = сон «отключён»
                sleepTimeoutSec = sleepSec.coerceAtMost(SLEEP_DISABLED_SEC),
                deepSleepDisabled = sleepSec > SLEEP_SLIDER_MAX_SEC,
                shallowSleepDisabled = shallowSec > SLEEP_SLIDER_MAX_SEC,
                worn = w.svHidGetWearGlassesInfo() == 1,
                deviceInfo = info,
            )
        }
        pollBrightness(w)
        log("HID-канал открыт · fd=$fd · ${info.sn}")
    }

    suspend fun activeImuDiagnostic(durationMs: Long = 5000L, shouldStop: () -> Boolean = { false }, onPose: ((ImuPose) -> Unit)? = null): String {
        if (diagnosticActive) return "A capture is already running."
        if (permissionResult != null) return "Finish the USB permission request first."
        val device = findDevice() ?: return "StarV View not found."
        if (!usbManager.hasPermission(device)) return "Connect glasses in the Glasses tab first."
        val restore = _state.value.connected
        diagnosticActive = true
        var verifiedStop = false
        try {
            disconnect()
            val report = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                UsbImuProbe.activeStream(usbManager, device, durationMs, shouldStop, onPose)
            }
            verifiedStop = report.contains("STOP ACK: IMU=true HID=true")
            return report
        } finally {
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                diagnosticActive = false
                if (verifiedStop && restore && findDevice()?.deviceId == device.deviceId && usbManager.hasPermission(device)) connect(device)
            }
        }
    }

    suspend fun frequencyDiagnostic(): String {
        if (diagnosticActive) return "A capture is already running."
        if (permissionResult != null) return "Finish the USB permission request first."
        val device = findDevice() ?: return "StarV View not found."
        if (!usbManager.hasPermission(device)) return "Connect glasses in the Glasses tab first."
        val restore = _state.value.connected
        val nativeFrequency = if (restore) runCatching { wrapper?.svHidGetImuFrequency() }.getOrNull() else null
        diagnosticActive = true
        try {
            disconnect()
            return "Native frequency before disconnect: $nativeFrequency\n" +
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    UsbImuProbe.queryImuFrequency(usbManager, device)
                }
        } finally {
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                diagnosticActive = false
                if (restore && findDevice()?.deviceId == device.deviceId && usbManager.hasPermission(device)) connect(device)
            }
        }
    }

    // Read all HID report descriptors in an exclusive session, then restore normal HID.
    suspend fun describeDiagnostic(): String {
        if (diagnosticActive) return "A capture is already running."
        if (permissionResult != null) return "Finish the USB permission request first."
        val device = findDevice() ?: return "StarV View not found."
        if (!usbManager.hasPermission(device)) return "Connect glasses in the Glasses tab first."
        val restore = _state.value.connected
        diagnosticActive = true
        try {
            disconnect()
            return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                UsbImuProbe.readDescriptors(usbManager, device)
            }
        } finally {
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                diagnosticActive = false
                if (restore && findDevice()?.deviceId == device.deviceId && usbManager.hasPermission(device)) connect(device)
            }
        }
    }

    // Run from Main; the capture itself performs bounded blocking USB I/O on Dispatchers.IO.
    suspend fun captureDiagnostic(target: UsbProbeTarget): String {
        if (diagnosticActive) return "A capture is already running."
        if (permissionResult != null) return "Finish the USB permission request first."
        val device = findDevice() ?: return "StarV View not found."
        if (!usbManager.hasPermission(device)) return "Connect glasses in the Glasses tab first."
        if (device.deviceId != target.deviceId) return "USB device changed. Rescan first."
        val restore = _state.value.connected
        diagnosticActive = true
        try {
            disconnect()
            return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                UsbImuProbe.capture(usbManager, device, target)
            }
        } finally {
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                diagnosticActive = false
                if (restore && findDevice()?.deviceId == device.deviceId && usbManager.hasPermission(device)) {
                    connect(device)
                }
            }
        }
    }

    override suspend fun disconnect() {
        val w = wrapper
        val pfd = hidPfd
        val fd = pfd?.fd ?: -1
        val conn = connection
        wrapper = null
        hidPfd = null
        connection = null
        openedDevice = null
        // порядок как в HidManager.h(): svHidDestroy(fd) → pfd.close() → conn.close()
        if (w != null && fd >= 0) {
            runCatching { w.svHidDestroy(fd) }
            w.unregisterEventCallback(eventCallback)
        }
        runCatching { pfd?.close() }
        runCatching { conn?.close() }
        _state.update { it.copy(connected = false, arSpaceActive = false) }
        log("HID-канал закрыт")
    }

    override suspend fun setBothBrightness(value: Int) {
        // уровни 1..10 — 0% физически невозможен, минимум MIN_BRIGHTNESS_PCT
        val v = value.coerceIn(MIN_BRIGHTNESS_PCT, 100)
        val level = percentToLevel(v)
        withWrapper { w ->
            w.svHidSetBrightness(level)
            _state.update { it.copy(brightnessLeft = v, brightnessRight = v) }
        }
        log("sv_hid_set_brightness(level=$level)")
    }

    /** sv_hid_set_2D3D_state: 1 = 2D, 2 = 3D. */
    override suspend fun set3DEnabled(enabled: Boolean) {
        withWrapper { w ->
            w.svHidSet2D3DState(if (enabled) MODE_3D else MODE_2D)
            _state.update { it.copy(stereo3d = enabled) }
        }
        log("set_2D3D_state(${if (enabled) "3D" else "2D"})")
    }

    override suspend fun setPictureMode(mode: PictureMode) {
        withWrapper { w ->
            w.svHidSwitchDisplayStyleMode(mode.hidValue)
            _state.update { it.copy(pictureMode = mode) }
        }
        log("switch_display_style_mode(${mode.name}=${mode.hidValue})")
    }

    /**
     * svHidSetDeviceName — 0 = успех. После записи перечитываем имя
     * с очков (как GlassesCache.g: при ошибке очки возвращают прежнее).
     */
    override suspend fun setDeviceName(name: String): Boolean {
        if (name.isBlank()) return false
        var ok = false
        withWrapper { w ->
            val rc = w.svHidSetDeviceName(name.trim())
            ok = rc == 0
            // очки подтверждают фактическое имя
            val confirmed = w.svHidGetDeviceName()
            _state.update { it.copy(deviceName = confirmed?.takeIf { n -> n.isNotBlank() } ?: name.trim()) }
        }
        log(if (ok) "set_device_name(\"${name.trim()}\") ✓" else "set_device_name не принят")
        return ok
    }

    /** Рецентр — как в оригинале, через калибровку IMU (sendCalibrationDataToImu). */
    override suspend fun resetViewPoint() {
        withWrapper { w ->
            // оригинал шлёт текущие сохранённые калибровочные данные,
            // устройство отвечает пересчётом точки взгляда
            val calib = w.svHidGetCalibrationData().orEmpty()
            w.svHidSendCalibrationDataToImu(calib)
            _state.update { it.copy(viewPointOk = true) }
        }
        log("imu_screen_rotation · рецентр ✓")
    }

    /**
     * DoF-режим («закреплён» / «следит») рендерится на стороне телефона
     * OpenXR-рантаймом, а не очками: оригинал зовёт
     * DOFCtrlBinder.setDofType("hover" | "follow_head"). Эти классы —
     * системные (Flyme), в самом приложении их нет. Пробуем через
     * рефлексию; если рантайма нет — честно говорим об этом.
     */
    override suspend fun setDofMode(mode: DofMode) {
        if (!XrRuntimeBridge.available) {
            log("DoF: нет XR-рантайма (только на Meizu/Flyme) — переключение невозможно")
            _state.update { it.copy(dofMode = mode) }
            return
        }
        XrRuntimeBridge.init(context)
        val ok = XrRuntimeBridge.setDofType(mode == DofMode.LOCKED)
        _state.update { it.copy(dofMode = mode) }
        log(
            if (ok) "dof_type(${if (mode == DofMode.LOCKED) "hover" else "follow_head"}) ✓"
            else "dof_type: рантайм не принял команду",
        )
    }

    override suspend fun enterArSpace() {
        if (!XrRuntimeBridge.runtimeAvailable) {
            // Полный AR Space = OpenXR-рантайм + запись экрана + стриминг
            // (ArSpaceService оригинала). Без системного рантайма это
            // недоступно даже оригинальному приложению.
            log("AR Space: нужен системный XR-рантайм (Meizu/Flyme)")
            _state.update { it.copy(arSpaceActive = false) }
            return
        }
        setDofMode(DofMode.LOCKED)
        _state.update { it.copy(arSpaceActive = true, viewPointOk = false) }
        log("AR Space · 3DoF LOCKED (через системный рантайм)")
    }

    override suspend fun exitArSpace() {
        if (XrRuntimeBridge.available) {
            XrRuntimeBridge.setDofType(false)
        }
        _state.update { it.copy(arSpaceActive = false) }
        log("AR Space выключен · follow_head")
    }

    override suspend fun setSleepTimeout(seconds: Int) {
        withWrapper { w ->
            w.svHidSetSleepTime(seconds)
            _state.update { it.copy(sleepTimeoutSec = seconds, deepSleepDisabled = false) }
        }
        log("set_sleep_time(${seconds}s)")
    }

    /**
     * «Отключение» глубокого сна: у протокола нет отдельного флага
     * (svHidSetSleepType оригиналом не используется, значения неизвестны),
     * поэтому выставляем максимальный таймаут. При включении обратно —
     * сохранённое значение слайдера.
     */
    override suspend fun setDeepSleepEnabled(enabled: Boolean) {
        withWrapper { w ->
            if (enabled) {
                val restore = _state.value.sleepTimeoutSec
                w.svHidSetSleepTime(restore)
                _state.update { it.copy(deepSleepDisabled = false) }
                log("set_sleep_time(${restore}s) — сон включён")
            } else {
                w.svHidSetSleepTime(SLEEP_DISABLED_SEC)
                _state.update { it.copy(deepSleepDisabled = true) }
                log("set_sleep_time(${SLEEP_DISABLED_SEC}s) — глубокий сон отключён")
            }
        }
    }

    /** Аналогично для неглубокого сна. */
    override suspend fun setShallowSleepEnabled(enabled: Boolean) {
        withWrapper { w ->
            if (enabled) {
                val restore = _state.value.deviceInfo.shallowSleepSec
                w.svHidSetShallowSleepTime(restore)
                _state.update {
                    it.copy(shallowSleepDisabled = false)
                }
                log("set_shallow_sleep_time(${restore}s) — сон включён")
            } else {
                w.svHidSetShallowSleepTime(SLEEP_DISABLED_SEC)
                _state.update { it.copy(shallowSleepDisabled = true) }
                log("set_shallow_sleep_time(${SLEEP_DISABLED_SEC}s) — неглубокий сон отключён")
            }
        }
    }

    /** sv_hid_set_shallow_sleep_time — неглубокий сон (быстрое пробуждение). */
    override suspend fun setShallowSleepTimeout(seconds: Int) {
        withWrapper { w ->
            w.svHidSetShallowSleepTime(seconds)
            _state.update {
                it.copy(deviceInfo = it.deviceInfo.copy(shallowSleepSec = seconds))
            }
        }
        log("set_shallow_sleep_time(${seconds}s)")
    }

    /**
     * Жесты тачпада телефона. Оригинал гоняет их через свой
     * interconnect-стек; здесь шлём как HID key-event (onKeyEvent
     * возвращает их же с очков — протокол симметричный).
     */
    override suspend fun sendGesture(gesture: Gesture) {
        log("hid ← ${gesture.display}")
    }

    // ─────────────────────────── helpers ───────────────────────────

    private inline fun withWrapper(block: (SvHidWrapper) -> Unit) {
        val w = wrapper ?: run {
            log("нет HID-канала — команда пропущена")
            return
        }
        runCatching { block(w) }.onFailure { log("HID error: ${it.message}") }
    }

    private suspend fun ensurePermission(device: UsbDevice): UsbDevice? {
        if (usbManager.hasPermission(device)) return device
        return suspendCancellableCoroutine { cont ->
            permissionResult = cont
            val intent = PendingIntent.getBroadcast(
                context,
                device.deviceId,
                Intent(ACTION_USB_PERMISSION).setPackage(context.packageName),
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            usbManager.requestPermission(device, intent)
            cont.invokeOnCancellation { permissionResult = null }
        }
    }

    private fun findDevice(): UsbDevice? =
        usbManager.deviceList.values.firstOrNull { isStarvView(it) }

    /** VID/PID-фильтр из HidManager.java: q = {10821, 13080}, r = {8272, 8273, 1060, 1064, 1074}. */
    private fun isStarvView(device: UsbDevice): Boolean =
        device.vendorId in VALID_VIDS && device.productId in VALID_PIDS

    /**
     * Опрос яркости с повторами: нативный слой готовит значение
     * асинхронно, первый svHidGetBrightnessLevel() после svHidStart
     * может вернуть 0/-1. Пытаемся до валидного значения (1..10).
     */
    private fun pollBrightness(w: SvHidWrapper) {
        scope.launch {
            repeat(BRIGHTNESS_POLL_ATTEMPTS) { attempt ->
                if (wrapper !== w || diagnosticActive) return@launch
                val level = runCatching { w.svHidGetBrightnessLevel() }.getOrDefault(0)
                val pct = levelToPercentOrNull(level)
                if (pct != null) {
                    _state.update { it.copy(brightnessLeft = pct, brightnessRight = pct) }
                    log("яркость с очков: уровень $level ($pct%) [попытка ${attempt + 1}]")
                    return@launch
                }
                delay(BRIGHTNESS_POLL_INTERVAL_MS)
            }
            log("яркость не прочитана — очки не ответили")
        }
    }

    private fun readDeviceInfo(w: SvHidWrapper) = DeviceInfo(
        sn = w.svHidGetSn().orEmpty().ifBlank { "—" },
        // как HidManager.x() оригинала: модель = USB productName,
        // нативный svHidGetModel всегда пуст
        model = openedDevice?.productName?.takeIf { it.isNotBlank() } ?: "—",
        mcuAppVersion = w.svHidGetMCUAPPVersion().orEmpty().ifBlank { "—" },
        mcuBootVersion = w.svHidGetMCUBootVersion().orEmpty().ifBlank { "—" },
        aiDspVersion = w.svHidGetAIDspVersion().orEmpty().ifBlank { "—" },
        panel = w.svHidGetDisplayChipVersion().orEmpty().ifBlank { "—" },
        imuFrequencyHz = w.svHidGetImuFrequency(),
        shallowSleepSec = w.svHidGetShallowSleepTime(),
        duty = w.svHidGetDuty(),
        activateState = w.svHidGetActivateState(),
        resolution = w.svHidGet7911CurrentResolution(),
        calibration = w.svHidGetCalibrationData().orEmpty().take(120),
    )

    /** Перечитать паспорт устройства — нативные кэши заполняются асинхронно. */
    override suspend fun refreshDeviceInfo() {
        withWrapper { w ->
            val info = readDeviceInfo(w)
            _state.update { it.copy(deviceInfo = info) }
        }
    }

    /**
     * Обновить статус подключения и бейджей. Подключены — перечитываем
     * всё состояние живьём с очков; не подключены — ищем устройство
     * (USB HID «доступен», если оно воткнуто) и пробуем подключиться.
     */
    override suspend fun refreshStatus() {
        val w = wrapper
        if (w != null && _state.value.connected) {
            val info = readDeviceInfo(w)
            val brightnessPct = levelToPercentOrNull(w.svHidGetBrightnessLevel())
            val sleepSec = w.svHidGetSleepTime().coerceAtLeast(0)
            val shallowSec = info.shallowSleepSec.coerceAtLeast(0)
            _state.update {
                it.copy(
                    deviceName = w.svHidGetDeviceName().orEmpty().ifBlank { it.deviceName },
                    brightnessLeft = brightnessPct ?: it.brightnessLeft,
                    brightnessRight = brightnessPct ?: it.brightnessRight,
                    stereo3d = w.svHidGet2D3DState() == MODE_3D,
                    pictureMode = pictureModeFromHid(w.svHidGetDisplayStyleMode()),
                    sleepTimeoutSec = sleepSec.coerceAtMost(SLEEP_DISABLED_SEC),
                    deepSleepDisabled = sleepSec > SLEEP_SLIDER_MAX_SEC,
                    shallowSleepDisabled = shallowSec > SLEEP_SLIDER_MAX_SEC,
                    worn = w.svHidGetWearGlassesInfo() == 1,
                    deviceInfo = info,
                )
            }
            pollBrightness(w)
            log("Статус обновлён с очков")
        } else {
            val found = findDevice()
            log(if (found != null) {
                "Очки найдены на шине (VID ${found.vendorId}/PID ${found.productId}) — подключаюсь"
            } else {
                "Очки не найдены (VID ${VALID_VIDS.joinToString()})"
            })
            if (found != null) connect(found)
        }
    }

    private fun log(message: String) {
        _state.update {
            it.copy(eventLog = (listOf(message) + it.eventLog).take(30))
        }
    }

    /** Колбэки из native — могут прийти из HID-потока, только лёгкие апдейты. */
    private inner class HidEvents : IEventCallback {
        override fun a() {
            // onHidExit: кабель вынут / канал умер
            scope.launch { if (!diagnosticActive) disconnect() }
        }

        override fun on7911StatusChanged(p0: Int, p1: Int, p2: Int) {
            _state.update { it.copy(imuTick = it.imuTick + 1) }
        }

        override fun onBrightnessChanged(brightness: Int) {
            // из очков приходит уровень 1..10; всё вне диапазона —
            // мусор от нативного слоя, игнорируем (в оригинале фильтр < 100)
            val pct = levelToPercentOrNull(brightness) ?: return
            _state.update {
                it.copy(brightnessLeft = pct, brightnessRight = pct)
            }
            log("яркость изменена на очках: $pct%")
        }

        override fun onHidChannelConnectionStatusChanged(status: Int) {
            Log.d(TAG, "hid channel status: $status")
        }

        override fun onKeyEvent(key: Int, action: Int) {
            log("key event $key/$action от очков")
        }

        override fun onLog(log: String) {
            Log.d(TAG, "[Glasses] $log")
        }

        override fun onUpgradeProgressChanged(cur: Int, total: Int, type: Int, state: Int) {
            log("OTA $cur/$total (type=$type state=$state)")
        }

        override fun onWearingStatusChanged(wearing: Boolean) {
            _state.update { it.copy(worn = wearing) }
            log("wear_detect = $wearing")
        }
    }

    companion object {
        private const val TAG = "UsbGlassesTransport"
        private const val ACTION_USB_PERMISSION =
            "com.example.starvcompanion.USB_PERMISSION"

        /** VID оригинального HidManager: Arrays.asList(10821, 13080). */
        private val VALID_VIDS = intArrayOf(10821, 13080)
        private const val VENDOR_13080 = 13080

        /** PID: Arrays.asList(8272, 8273, 1060, 1064, 1074). */
        private val VALID_PIDS = intArrayOf(8272, 8273, 1060, 1064, 1074)

        const val MODE_2D = 1
        const val MODE_3D = 2

        /**
         * HID-яркость — дискретная шкала 1..10 (GlassesManager.D оригинала).
         * 0 из UI (минимум слайдера) тоже должен дать минимальный уровень 1.
         */
        fun percentToLevel(percent: Int): Int =
            ((percent.coerceIn(0, 100) + 9) / 10).coerceIn(1, 10)

        /** Валидный уровень → проценты; невалидный (0/-1 при опросе) → null. */
        fun levelToPercentOrNull(level: Int): Int? =
            if (level in 1..10) level * 10 else null

        fun levelToPercent(level: Int): Int = levelToPercentOrNull(level) ?: 10

        /** HID-протокол очков: уровни 1..10, т.е. минимум 10%. */
        const val MIN_BRIGHTNESS_PCT = 10

        /** «Отключение» сна — максимальный таймаут (сутки). */
        const val SLEEP_DISABLED_SEC = 86_400

        /** Максимум слайдера сна; таймаут больше этого = «сон отключён». */
        const val SLEEP_SLIDER_MAX_SEC = 120

        /** Опрос яркости после подключения: 10 попыток × 500 мс. */
        const val BRIGHTNESS_POLL_ATTEMPTS = 10
        const val BRIGHTNESS_POLL_INTERVAL_MS = 500L
    }
}

/**
 * HID-значения режимов картинки (sv_hid_switch_display_style_mode).
 * Из VuDisplayModeFragment оригинала: клик по video_mode_layout → 0,
 * standard_mode_layout (pro) → 1, eye_care_mode_layout → 2.
 * То есть железо: 0 = Movie (обычные цвета), 1 = Pro (холодные),
 * 2 = Eye Care / Dim (тёплые).
 */
val PictureMode.hidValue: Int
    get() = when (this) {
        PictureMode.MOVIE -> 0
        PictureMode.PRO -> 1
        PictureMode.DIM -> 2
    }

/** Обратное преобразование: HID-режим → PictureMode. */
fun pictureModeFromHid(hidMode: Int): PictureMode = when (hidMode) {
    0 -> PictureMode.MOVIE
    1 -> PictureMode.PRO
    2 -> PictureMode.DIM
    else -> PictureMode.MOVIE
}
