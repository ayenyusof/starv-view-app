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
            appendLine("StarV USB diagnostics v1.2 experimental")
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
