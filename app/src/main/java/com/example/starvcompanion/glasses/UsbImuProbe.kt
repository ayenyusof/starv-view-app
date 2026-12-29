package com.example.starvcompanion.glasses

import android.content.Context
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.hardware.usb.UsbRequest
import android.os.SystemClock
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.nio.ByteBuffer
import java.util.Locale
import java.util.concurrent.TimeoutException

data class UsbProbeTarget(val deviceId: Int, val interfaceIndex: Int, val endpointIndex: Int, val label: String)
data class UsbProbeInventory(val report: String, val targets: List<UsbProbeTarget>)

object UsbImuProbe {
    private val vids = setOf(10821, 13080)
    private val pids = setOf(8272, 8273, 1060, 1064, 1074)

    private fun hex(n: Int) = String.format(Locale.ROOT, "%04X", n)
    private fun bytes(data: ByteArray) = data.joinToString(" ") { String.format(Locale.ROOT, "%02X", it.toInt() and 255) }
    private fun matches(d: UsbDevice) = d.vendorId in vids && d.productId in pids

    fun inventory(context: Context): UsbProbeInventory {
        val manager = context.getSystemService(Context.USB_SERVICE) as UsbManager
        val devices = manager.deviceList.values.sortedBy { it.deviceId }
        val targets = mutableListOf<UsbProbeTarget>()
        val report = buildString {
            appendLine("StarV USB diagnostics v1.5.1 experimental")
            appendLine("USB devices: ${devices.size}")
            for (d in devices) {
                appendLine("VID=${hex(d.vendorId)} PID=${hex(d.productId)} class=${d.deviceClass} StarV=${matches(d)} permission=${manager.hasPermission(d)}")
                if (!matches(d)) continue
                for (i in 0 until d.interfaceCount) {
                    val intf = d.getInterface(i)
                    appendLine("  Interface index=$i id=${intf.id} alt=${intf.alternateSetting} class=${intf.interfaceClass} subclass=${intf.interfaceSubclass} protocol=${intf.interfaceProtocol}")
                    for (e in 0 until intf.endpointCount) {
                        val ep = intf.getEndpoint(e)
                        val input = ep.direction == UsbConstants.USB_DIR_IN
                        val label = "IF ${intf.id}/alt ${intf.alternateSetting} EP 0x${hex(ep.address)}"
                        appendLine("    $label ${if (input) "IN" else "OUT"} type=${ep.type} max=${ep.maxPacketSize} interval=${ep.interval}")
                        if (input && intf.alternateSetting == 0 &&
                            intf.interfaceClass in setOf(UsbConstants.USB_CLASS_HID, UsbConstants.USB_CLASS_VENDOR_SPEC) &&
                            ep.type in setOf(UsbConstants.USB_ENDPOINT_XFER_INT, UsbConstants.USB_ENDPOINT_XFER_BULK) &&
                            ep.maxPacketSize in 1..4096) {
                            targets.add(UsbProbeTarget(d.deviceId, i, e, label))
                        }
                    }
                }
            }
            appendLine("Endpoint types: 2=bulk, 3=interrupt. No output commands sent.")
        }
        return UsbProbeInventory(report, targets)
    }

    // USB standard GET_DESCRIPTOR: read only, no SET_REPORT or vendor commands.
    fun readDescriptors(manager: UsbManager, device: UsbDevice): String {
        if (!matches(device)) return "Not a recognised StarV device."
        val conn = manager.openDevice(device) ?: return "USB open failed."
        try {
            return buildString {
                appendLine("HID descriptor scan VID=${hex(device.vendorId)} PID=${hex(device.productId)}")
                val raw = conn.rawDescriptors
                appendLine("Configuration descriptors (${raw.size} bytes): ${bytes(raw.take(4096).toByteArray())}")
                val lengths = mutableMapOf<Int, Int>()
                var i = 0
                var iface = -1
                var alt = -1
                fun u(index: Int) = raw[index].toInt() and 255
                while (i + 2 <= raw.size) {
                    val n = u(i)
                    if (n < 2 || i + n > raw.size) break
                    when (u(i + 1)) {
                        4 -> if (n >= 9) { iface = u(i + 2); alt = u(i + 3) }
                        0x21 -> if (alt == 0 && n >= 6) {
                            for (j in 0 until u(i + 5)) {
                                val pos = i + 6 + j * 3
                                if (pos + 2 >= i + n) break
                                if (u(pos) == 0x22) lengths[iface] = u(pos + 1) or (u(pos + 2) shl 8)
                            }
                        }
                    }
                    i += n
                }
                for (index in 0 until device.interfaceCount) {
                    val intf = device.getInterface(index)
                    if (intf.interfaceClass != UsbConstants.USB_CLASS_HID || intf.alternateSetting != 0) continue
                    val expected = lengths[intf.id]
                    val cap = (expected ?: 4096).coerceIn(1, 4096)
                    val data = ByteArray(cap)
                    appendLine("Interface ${intf.id}: advertised report length=${expected ?: "unknown"}")
                    var claimed = false
                    try {
                        // Some devices accept this request without claiming; try that first.
                        var count = conn.controlTransfer(0x81, 0x06, 0x2200, intf.id, data, data.size, 1200)
                        if (count <= 0) {
                            claimed = conn.claimInterface(intf, false)
                            if (claimed) count = conn.controlTransfer(0x81, 0x06, 0x2200, intf.id, data, data.size, 1200)
                        }
                        appendLine("GET_DESCRIPTOR result=$count")
                        if (count > 0) {
                            val report = data.copyOf(count)
                            appendLine("Report hex: ${bytes(report)}")
                            appendLine(summarizeReport(report))
                            if (expected != null && count < expected) appendLine("Warning: short report descriptor")
                        } else appendLine("Unavailable; no forced claim attempted.")
                    } catch (e: Exception) {
                        appendLine("Descriptor error: ${e.javaClass.simpleName}: ${e.message}")
                    } finally {
                        if (claimed) runCatching { conn.releaseInterface(intf) }
                    }
                }
                appendLine("No sensor configuration, firmware, or calibration writes performed.")
            }
        } finally {
            conn.close()
        }
    }

    private fun summarizeReport(data: ByteArray): String {
        data class Globals(var page: Long = 0, var size: Long = 0, var count: Long = 0, var id: Long = 0)
        var g = Globals()
        val stack = java.util.ArrayDeque<Globals>()
        val pages = linkedSetOf<Long>()
        val usages = linkedSetOf<String>()
        val bits = linkedMapOf<Pair<String, Long>, Long>()
        fun u(i: Int) = data[i].toInt() and 255
        var i = 0
        while (i < data.size) {
            val prefix = u(i++)
            if (prefix == 0xFE) {
                if (i + 2 > data.size) break
                val n = u(i); i += 2
                if (i + n > data.size) break
                i += n; continue
            }
            val n = if ((prefix and 3) == 3) 4 else prefix and 3
            if (i + n > data.size) break
            var value = 0L
            for (j in 0 until n) value = value or (u(i + j).toLong() shl (8 * j))
            i += n
            when (prefix and 0xFC) {
                0x04 -> { g.page = value; pages.add(value) }
                0x74 -> g.size = value
                0x94 -> g.count = value
                0x84 -> g.id = value
                0xA4 -> stack.push(g.copy())
                0xB4 -> if (stack.isNotEmpty()) g = stack.pop()
                0x08 -> usages.add("0x${g.page.toString(16)}:0x${value.toString(16)}")
                0x80, 0x90, 0xB0 -> {
                    val type = when (prefix and 0xFC) { 0x80 -> "Input"; 0x90 -> "Output"; else -> "Feature" }
                    if (g.size <= 65536 && g.count <= 65536) {
                        val key = type to g.id
                        bits[key] = (bits[key] ?: 0L) + g.size * g.count
                    }
                }
            }
        }
        return buildString {
            appendLine("Usage pages: ${pages.joinToString { "0x" + it.toString(16) }}")
            appendLine("Usages (page:id): ${usages.take(100).joinToString()}")
            for ((key, value) in bits) appendLine("${key.first} report ID=${key.second} payloadBits=$value bytes=${(value + 7) / 8 + if (key.second != 0L) 1 else 0}")
        }.trimEnd()
    }

    // Read-only IMU frequency query documented in xraydeath/starv-view-qt protocol.h.
    // Report ID 0 is not transmitted on the raw USB interrupt endpoint.
    suspend fun queryImuFrequency(manager: UsbManager, device: UsbDevice): String {
        if (!matches(device)) return "Not a recognised StarV device."
        val report = StringBuilder("Known IMU frequency query (no setting changes)\n")
        for (i in 0 until device.interfaceCount) {
            currentCoroutineContext().ensureActive()
            val intf = device.getInterface(i)
            if (intf.alternateSetting != 0 || intf.interfaceClass != UsbConstants.USB_CLASS_HID) continue
            val eps = (0 until intf.endpointCount).map { intf.getEndpoint(it) }
            val output = eps.firstOrNull { it.direction == UsbConstants.USB_DIR_OUT && it.type == UsbConstants.USB_ENDPOINT_XFER_INT && it.maxPacketSize == 64 } ?: continue
            val input = eps.firstOrNull { it.direction == UsbConstants.USB_DIR_IN && it.type == UsbConstants.USB_ENDPOINT_XFER_INT && it.maxPacketSize == 64 } ?: continue
            report.appendLine("IF ${intf.id}: OUT=0x${hex(output.address)} IN=0x${hex(input.address)}")
            val conn = manager.openDevice(device)
            if (conn == null) { report.appendLine("USB open failed."); continue }
            var claimed = false
            var txRequest: UsbRequest? = null
            var rxRequest: UsbRequest? = null
            try {
                claimed = conn.claimInterface(intf, false)
                if (!claimed) { report.appendLine("Interface busy."); continue }
                val tx = UsbRequest()
                txRequest = tx
                val rx = UsbRequest()
                rxRequest = rx
                if (!tx.initialize(conn, output) || !rx.initialize(conn, input)) {
                    report.appendLine("Request init failed."); continue
                }
                val frame = ByteArray(64)
                val prefix = byteArrayOf(0x42, 0x00, 0x0F, 0x06, 0x03, 0x06, 0x00, 0xFF.toByte())
                prefix.copyInto(frame)
                val txBuffer = ByteBuffer.allocateDirect(64)
                txBuffer.put(frame); txBuffer.flip()
                report.appendLine("TX: ${bytes(frame)}")
                if (!tx.queue(txBuffer)) { report.appendLine("TX queue failed."); continue }
                val txDone = conn.requestWait(1000)
                if (txDone !== tx) { report.appendLine("TX completion unavailable."); continue }
                report.appendLine("TX transferred=${txBuffer.position()} bytes")
                val stop = SystemClock.elapsedRealtime() + 2500
                var found = false
                var received = 0
                val rxBuffer = ByteBuffer.allocateDirect(64)
                while (received < 40 && SystemClock.elapsedRealtime() < stop) {
                    currentCoroutineContext().ensureActive()
                    rxBuffer.clear()
                    if (!rx.queue(rxBuffer)) break
                    val done = conn.requestWait((stop - SystemClock.elapsedRealtime()).coerceAtLeast(1))
                    if (done !== rx) break
                    val count = rxBuffer.position()
                    if (count <= 0) continue
                    rxBuffer.flip()
                    val data = ByteArray(count); rxBuffer.get(data)
                    received++
                    report.appendLine("RX $received: ${bytes(data)}")
                    if (count >= 8 && (data[0].toInt() and 255) == 0x42 &&
                        (data[4].toInt() and 255) == 3 && (data[5].toInt() and 255) == 6) {
                        report.appendLine("Matched IMU frequency reply. Code byte[6]=${data[6].toInt() and 255}; native mapping Hz=${frequencyHz(data[6].toInt() and 255)}")
                        found = true
                        break
                    }
                }
                if (!found) report.appendLine("No matching frequency response.")
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: TimeoutException) {
                report.appendLine("USB timeout.")
            } catch (e: Exception) {
                report.appendLine("USB error: ${e.javaClass.simpleName}: ${e.message}")
            } finally {
                runCatching { txRequest?.cancel() }
                runCatching { rxRequest?.cancel() }
                runCatching { txRequest?.close() }
                runCatching { rxRequest?.close() }
                if (claimed) runCatching { conn.releaseInterface(intf) }
                conn.close()
            }
        }
        report.appendLine("Only the documented frequency query was sent; no IMU enable, firmware or calibration commands.")
        return report.toString()
    }

    private fun frequencyHz(code: Int): String = when (code) {
        0, 15 -> "500"
        7 -> "200"
        8 -> "100"
        9 -> "50"
        10 -> "25"
        11 -> "12.5"
        else -> "unknown"
    }

    // Frame layout recovered from sv_hid_set_imu (0x4d9d4) and
    // sv_hid_getHmdCmdData_Ext case 0x6d (0x68cb4) in bundled libsv_hid.so.
    private fun streamFrame(enable: Boolean, imu: Boolean): ByteArray {
        val state = if (enable) 1 else 0
        val f = ByteArray(64)
        f[0] = 0x42
        f[3] = if (imu) 0x3e else 0x06
        f[4] = 3
        f[5] = if (imu) 1 else 7
        f[6] = state.toByte()
        if (imu) { f[8] = 3; f[63] = 0xff.toByte() }
        else f[7] = 0xff.toByte()
        val sum = (3 until if (imu) 63 else 7).sumOf { f[it].toInt() and 255 }
        f[1] = (sum shr 8).toByte()
        f[2] = sum.toByte()
        return f
    }

    suspend fun activeStream(manager: UsbManager, device: UsbDevice, durationMs: Long = 5000L, shouldStop: () -> Boolean = { false }, onPose: ((ImuPose) -> Unit)? = null): String {
        // Only the verified hardware variant; do not apply these packets to another VID/PID.
        if (device.vendorId != 0x2A45 || device.productId != 0x2050) return "Active test not supported for this VID/PID."
        val window = durationMs.coerceIn(5000L, 900000L)
        val report = StringBuilder("Active IMU test: ${window / 1000} seconds; frequency unchanged.\n")
        val tracker = ImuTracker()
        var lastPoseUpdate = -100L
        val control = (0 until device.interfaceCount).map { device.getInterface(it) }
            .firstOrNull { it.id == 3 && it.alternateSetting == 0 && it.interfaceClass == UsbConstants.USB_CLASS_HID }
            ?: return "Control interface 3 missing."
        val sensor = (0 until device.interfaceCount).map { device.getInterface(it) }
            .firstOrNull { it.id == 4 && it.alternateSetting == 0 && it.interfaceClass == UsbConstants.USB_CLASS_HID }
        fun endpoint(intf: android.hardware.usb.UsbInterface, address: Int) =
            (0 until intf.endpointCount).map { intf.getEndpoint(it) }.firstOrNull {
                it.address == address && it.type == UsbConstants.USB_ENDPOINT_XFER_INT && it.maxPacketSize == 64
            }
        val out = endpoint(control, 0x03) ?: return "Control OUT missing."
        val input = endpoint(control, 0x83) ?: return "Control IN missing."
        val conn = manager.openDevice(device) ?: return "USB open failed."
        val claimed = mutableListOf<android.hardware.usb.UsbInterface>()
        class Reader(val ep: Int, val request: UsbRequest, val buffer: ByteBuffer, var packets: Int = 0,
            var changed: Int = 0, var last: ByteArray? = null, var samples: Int = 0, var sampleAt: Long = -100L,
            val signatures: MutableMap<String, Int> = linkedMapOf())
        val readers = mutableListOf<Reader>()
        var attempted = false
        var tx: UsbRequest? = null
        var start = 0L
        var captureElapsed = 0L
        // The control and sensor requests remain valid until the session is closed.
        val pending = mutableListOf<Reader>()
        var lastValidAt = 0L
        var waitTimeouts = 0
        var maxSilenceMs = 0L
        var lastHeartbeat = 0L
        var endReason = "not started"
        var queueFailures = 0
        val writes = mutableListOf<Pair<UsbRequest, ByteBuffer>>()
        val startReplies = mutableSetOf<Int>()
        val endReplies = mutableSetOf<Int>()
        fun queueReader(reader: Reader) {
            if (pending.none { it === reader }) {
                reader.buffer.clear()
                if (reader.request.queue(reader.buffer)) pending.add(reader)
                else { queueFailures++; report.appendLine("RX queue failed EP 0x${hex(reader.ep)}") }
            }
        }
        fun readCompleted(done: UsbRequest, stopping: Boolean): Boolean {
            val reader = pending.firstOrNull { it.request === done } ?: return false
            pending.remove(reader)
            val n = reader.buffer.position()
            if (reader.ep == 0x83 && n >= 10) {
                val data = reader.buffer
                val command = data.get(7).toInt() and 255
                if (data.get(0) == 0x42.toByte() && data.get(4) == 0x29.toByte() &&
                    data.get(5) == 1.toByte() && data.get(6) == 3.toByte() &&
                    data.get(8) == 0.toByte() && data.get(9) == 0xff.toByte()) {
                    if (stopping && command in startReplies) endReplies.add(command)
                    else startReplies.add(command)
                }
            }
            queueReader(reader)
            return true
        }
        fun finishCommand(imu: Boolean): Boolean {
            val name = if (imu) "IMU disable" else "HID stream disable"
            val command = if (imu) 1 else 7
            try {
                val request = UsbRequest()
                val buffer = ByteBuffer.allocateDirect(64)
                writes.add(request to buffer)
                if (!request.initialize(conn, out)) return false
                buffer.put(streamFrame(false, imu)); buffer.flip()
                readers.forEach { queueReader(it) }
                if (!request.queue(buffer)) return false
                var sent = false
                val deadline = SystemClock.elapsedRealtime() + 1800L
                while (SystemClock.elapsedRealtime() < deadline) {
                    val done = conn.requestWait((deadline-SystemClock.elapsedRealtime()).coerceAtLeast(1)) ?: break
                    if (done === request) sent = buffer.position() == 64
                    else readCompleted(done, true)
                    if (sent && command in endReplies) {
                        report.appendLine("$name: transfer and ACK confirmed")
                        return true
                    }
                }
                report.appendLine("$name: confirmation missing, transfer=$sent")
            } catch (e: Exception) {
                report.appendLine("$name: ${e.javaClass.simpleName}: ${e.message}")
            }
            return false
        }
        fun send(frame: ByteArray, name: String): Boolean {
            report.appendLine("$name TX: ${bytes(frame)}")
            val req = UsbRequest()
            tx = req
            try {
                if (!req.initialize(conn, out)) return false
                val b = ByteBuffer.allocateDirect(64)
                b.put(frame); b.flip()
                if (!req.queue(b)) return false
                val done = conn.requestWait(1000)
                val ok = done === req && b.position() == 64
                report.appendLine("$name transferred=${b.position()} success=$ok")
                return ok
            } catch (e: Exception) {
                report.appendLine("$name error: ${e.javaClass.simpleName}: ${e.message}")
                return false
            } finally {
                runCatching { req.cancel() }
                runCatching { req.close() }
                tx = null
            }
        }
        fun addReader(ep: android.hardware.usb.UsbEndpoint) {
            val req = UsbRequest()
            if (req.initialize(conn, ep)) readers.add(Reader(ep.address, req, ByteBuffer.allocateDirect(64)))
            else { req.close(); report.appendLine("RX init failed EP 0x${hex(ep.address)}") }
        }
        try {
            if (!conn.claimInterface(control, false)) return "Interface 3 busy; no forced claim."
            claimed.add(control)
            addReader(input)
            if (sensor != null) {
                if (conn.claimInterface(sensor, false)) {
                    claimed.add(sensor)
                    endpoint(sensor, 0x85)?.let { addReader(it) }
                } else report.appendLine("Interface 4 busy; no forced claim.")
            }
            if (readers.none { it.ep == 0x83 } || readers.none { it.ep == 0x85 }) return "Required control/sensor input unavailable."
            attempted = true
            val imuOk = send(streamFrame(true, true), "IMU enable")
            val streamOk = imuOk && send(streamFrame(true, false), "HID stream enable")
            if (streamOk) {
                start = SystemClock.elapsedRealtime()
                lastValidAt = start
                endReason = "duration reached"
                readers.forEach { queueReader(it) }
                while (!shouldStop() && pending.isNotEmpty() && SystemClock.elapsedRealtime() - start < window) {
                    currentCoroutineContext().ensureActive()
                    val now = SystemClock.elapsedRealtime()
                    val silence = now-lastValidAt
                    maxSilenceMs = maxOf(maxSilenceMs,silence)
                    if(now-start-lastHeartbeat >= 30000L) {
                        lastHeartbeat=now-start
                        report.appendLine("Heartbeat t=${lastHeartbeat}ms valid sensor silence=${silence}ms pending=${pending.size} timeouts=$waitTimeouts")
                    }
                    if (manager.deviceList.values.none { it.deviceId == device.deviceId }) {
                        endReason="USB device detached";break
                    }
                    if (queueFailures>0 || pending.none { it.ep==0x85 }) {
                        endReason="Sensor RX queue unavailable";break
                    }
                    if(silence>=2000L) {
                        endReason="IMU data timeout";break
                    }
                    val done = try {
                        conn.requestWait((window - (SystemClock.elapsedRealtime() - start)).coerceIn(1L,250L))
                    } catch (_: TimeoutException) {
                        waitTimeouts++
                        continue
                    }
                    val reader = pending.firstOrNull { it.request === done } ?: run { endReason="Unexpected USB completion"; null }
                    if(reader==null) break
                    pending.remove(reader)
                    val n = reader.buffer.position()
                    if (n > 0) {
                        reader.buffer.flip()
                        val data = ByteArray(n); reader.buffer.get(data)
                        if (reader.ep == 0x83 && n >= 10 && data[0] == 0x42.toByte() &&
                            data[4] == 0x29.toByte() && data[5] == 1.toByte() &&
                            data[6] == 3.toByte() && data[8] == 0.toByte() && data[9] == 0xff.toByte())
                            startReplies.add(data[7].toInt() and 255)
                        reader.packets++
                        if (reader.last?.contentEquals(data) == false) reader.changed++
                        reader.last = data
                        val signature = if (n >= 6 && data[0] == 0x42.toByte())
                            "42/" + bytes(data.copyOfRange(4,6)) else "other/" + bytes(data.take(2).toByteArray())
                        if (reader.signatures.size < 80 || reader.signatures.containsKey(signature))
                            reader.signatures[signature] = (reader.signatures[signature] ?: 0) + 1
                        val elapsed = SystemClock.elapsedRealtime() - start
                        if (reader.ep == 0x85) {
                            val pose = tracker.accept(data)
                            if(pose!=null) lastValidAt=SystemClock.elapsedRealtime()
                            if (pose != null && elapsed - lastPoseUpdate >= 16) {
                                onPose?.invoke(pose)
                                lastPoseUpdate = elapsed
                            }
                        }
                        if (reader.samples < 24 && (reader.samples < 4 || elapsed - reader.sampleAt >= 1000)) {
                            report.appendLine("EP 0x${hex(reader.ep)} t=${elapsed}ms len=$n ${bytes(data)}")
                            reader.samples++
                            reader.sampleAt = elapsed
                        }
                    }
                    queueReader(reader)
                }
                if(shouldStop())endReason="User requested stop"
                else if(pending.isEmpty())endReason="No pending USB requests"
            } else {endReason="Enable transfer failed";report.appendLine("Enable transfer failed; stopping.")}
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            endReason="Capture exception"
            report.appendLine("Capture error: ${e.javaClass.simpleName}: ${e.message}")
        } finally {
            if (start != 0L) captureElapsed = SystemClock.elapsedRealtime() - start
            report.appendLine("Session end: $endReason; waitTimeouts=$waitTimeouts; queueFailures=$queueFailures; maxSensorSilenceMs=$maxSilenceMs; devicePresent=${manager.deviceList.values.any { it.deviceId==device.deviceId }}")
            try {
                if (attempted) {
                    val a = finishCommand(true)
                    val b = finishCommand(false)
                    report.appendLine("STOP ACK: IMU=$a HID=$b")
                    if (!a || !b) report.appendLine("Stop not fully verified. Unplug/reconnect glasses.")
                }
            } finally {
                // Do not call requestWait after any queued requests are closed.
                for (reader in readers) runCatching { reader.request.cancel() }
                for ((request, _) in writes) runCatching { request.cancel() }
                runCatching { tx?.cancel() }
                for (reader in readers) runCatching { reader.request.close() }
                for ((request, _) in writes) runCatching { request.close() }
                runCatching { tx?.close() }
                for (intf in claimed.asReversed()) runCatching { conn.releaseInterface(intf) }
                conn.close()
            }
        }
        report.appendLine("Capture durationMs=$captureElapsed")
        report.appendLine(tracker.summary())
        for (reader in readers) {
            report.appendLine("EP 0x${hex(reader.ep)} packets=${reader.packets} changes=${reader.changed} samples=${reader.samples}")
            report.appendLine("Signatures: ${reader.signatures}")
        }
        report.appendLine("Experimental orientation; axes and units require physical validation. No frequency, calibration or firmware writes. Unplug/reconnect after test.")
        return report.toString()
    }

    suspend fun capture(manager: UsbManager, device: UsbDevice, target: UsbProbeTarget): String {
        val intf = device.getInterface(target.interfaceIndex)
        val ep = intf.getEndpoint(target.endpointIndex)
        if (!matches(device) || intf.alternateSetting != 0 ||
            intf.interfaceClass !in setOf(UsbConstants.USB_CLASS_HID, UsbConstants.USB_CLASS_VENDOR_SPEC) ||
            ep.direction != UsbConstants.USB_DIR_IN ||
            ep.type !in setOf(UsbConstants.USB_ENDPOINT_XFER_INT, UsbConstants.USB_ENDPOINT_XFER_BULK) ||
            ep.maxPacketSize !in 1..4096) return "Endpoint not eligible."
        val connection = manager.openDevice(device) ?: return "USB open failed."
        var claimed = false
        var request: UsbRequest? = null
        val report = StringBuilder()
        val start = SystemClock.elapsedRealtime()
        var total = 0
        var sampleCount = 0
        var lastSample = -100L
        var previous: ByteArray? = null
        var changes = 0
        var reason = "Capture window completed."
        try {
            report.appendLine("VID=${hex(device.vendorId)} PID=${hex(device.productId)} ${target.label}")
            // Never force claim, detach a driver, set an alternate interface or send a control/output request.
            claimed = connection.claimInterface(intf, false)
            if (!claimed) return report.appendLine("Interface busy; no forced claim attempted.").toString()
            val r = UsbRequest()
            request = r
            if (!r.initialize(connection, ep)) return report.appendLine("USB request initialization failed.").toString()
            val buffer = ByteBuffer.allocateDirect(ep.maxPacketSize)
            while (total < 10000) {
                currentCoroutineContext().ensureActive()
                val remaining = 5000L - (SystemClock.elapsedRealtime() - start)
                if (remaining <= 0) break
                buffer.clear()
                if (!r.queue(buffer)) { reason = "USB queue failed."; break }
                val completed = try {
                    connection.requestWait(remaining)
                } catch (_: TimeoutException) {
                    r.cancel()
                    reason = "Read timed out; no further packets."
                    break
                }
                if (completed !== r) { reason = "USB request ended."; break }
                val count = buffer.position()
                if (count <= 0) continue
                buffer.flip()
                val data = ByteArray(count)
                buffer.get(data)
                total++
                if (previous?.contentEquals(data) == false) changes++
                previous = data
                val elapsed = SystemClock.elapsedRealtime() - start
                if (sampleCount < 260 && (sampleCount < 10 || elapsed - lastSample >= 20)) {
                    report.appendLine("t=${elapsed}ms len=$count ${bytes(data.take(128).toByteArray())}${if (count > 128) " [truncated]" else ""}")
                    sampleCount++
                    lastSample = elapsed
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            reason = "USB error: ${e.javaClass.simpleName}: ${e.message}"
        } finally {
            runCatching { request?.cancel() }
            runCatching { request?.close() }
            if (claimed) runCatching { connection.releaseInterface(intf) }
            connection.close()
        }
        report.appendLine("Packets=$total changes=$changes samples=$sampleCount durationMs=${SystemClock.elapsedRealtime() - start}")
        report.appendLine(reason)
        report.appendLine("Raw packet data is not decoded IMU orientation. No firmware or calibration writes performed.")
        return report.toString()
    }
}
