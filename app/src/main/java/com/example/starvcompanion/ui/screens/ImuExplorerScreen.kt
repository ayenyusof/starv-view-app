package com.example.starvcompanion.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.example.starvcompanion.glasses.GlassesServiceHolder
import com.example.starvcompanion.glasses.UsbImuProbe
import com.example.starvcompanion.settings.tr
import com.example.starvcompanion.ui.components.GlassCard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun ImuExplorerScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var inventory by remember { mutableStateOf(UsbImuProbe.inventory(context)) }
    var capture by remember { mutableStateOf("") }
    var running by remember { mutableStateOf(false) }
    val poseFlow = remember { kotlinx.coroutines.flow.MutableStateFlow<com.example.starvcompanion.glasses.ImuPose?>(null) }
    val pose by poseFlow.collectAsState()

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        OutlinedButton(onClick = onBack, enabled = !running) { Text(tr("Назад", "Back", "Kembali")) }
        Text("IMU Explorer v1.3", style = MaterialTheme.typography.headlineSmall)
        GlassCard(title = tr("Эксперимент", "Experimental diagnostics", "Diagnostik eksperimen")) {
            Text(tr("Это необработанные USB-пакеты, не углы головы. На время теста HID отключается. Не запускайте другие приложения очков.",
                "Raw USB packets, not head angles. Capture pauses normal HID controls. Close other glasses apps before testing.",
                "Paket USB mentah, bukan sudut kepala. Rakaman menjeda kawalan HID biasa. Tutup aplikasi cermin mata lain sebelum menguji."))
            Text(tr("Держите телефон неподвижно. Сначала очки неподвижны, затем медленно поверните их.",
                "Keep the phone still. Hold the glasses still first, then rotate the glasses slowly during the five-second test.",
                "Pastikan telefon tidak bergerak. Mula dengan cermin mata statik, kemudian putarkan perlahan semasa ujian lima saat."))
            OutlinedButton(enabled = !running, onClick = { inventory = UsbImuProbe.inventory(context) }) {
                Text(tr("Обновить USB", "Rescan USB", "Imbas semula USB"))
            }
            SelectionContainer { Text(inventory.report, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) }
        }
        GlassCard(title = tr("Дескрипторы HID", "HID Report Descriptors", "Deskriptor laporan HID")) {
            Text(tr("Чтение форматов отчетов всех интерфейсов HID без настройки IMU.",
                "Read report formats for all HID interfaces without changing IMU settings.",
                "Baca format laporan semua interface HID tanpa mengubah tetapan IMU."))
            Button(enabled = !running, onClick = {
                running = true
                capture = ""
                scope.launch {
                    try {
                        capture = GlassesServiceHolder.transport?.describeDiagnostic() ?: "USB transport unavailable."
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        capture = "Descriptor error: ${e.message}"
                    } finally {
                        running = false
                        inventory = UsbImuProbe.inventory(context)
                    }
                }
            }) { Text(tr("Читать дескрипторы HID", "Read HID Descriptors", "Baca Deskriptor HID")) }
        }
        GlassCard(title = tr("Частота IMU", "IMU frequency query", "Pertanyaan frekuensi IMU")) {
            Text(tr("Проверяет известную команду чтения на обоих интерфейсах HID.",
                "Tests the documented read-only command on both HID interfaces.",
                "Menguji arahan bacaan yang diketahui pada kedua-dua interface HID."))
            Button(enabled = !running, onClick = {
                running = true
                capture = ""
                scope.launch {
                    try {
                        capture = GlassesServiceHolder.transport?.frequencyDiagnostic() ?: "USB transport unavailable."
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        capture = "Query error: ${e.message}"
                    } finally {
                        running = false
                        inventory = UsbImuProbe.inventory(context)
                    }
                }
            }) { Text(tr("Читать частоту IMU", "Query IMU Frequency", "Baca Frekuensi IMU")) }
        }
        GlassCard(title = tr("Активный тест IMU", "Active IMU test", "Ujian IMU aktif")) {
            Text(tr("Снимите очки. Тест включает поток на 5 секунд и затем отправляет команды остановки. Частота не изменяется.",
                "Remove glasses from your face. This test enables streaming for 5 seconds, then sends stop commands. Frequency is unchanged. Unplug/reconnect afterward.",
                "Tanggalkan cermin mata. Ujian mengaktifkan aliran selama 5 saat, kemudian menghantar arahan berhenti. Frekuensi tidak diubah. Cabut dan sambung semula selepas ujian."))
            Button(enabled = !running, onClick = {
                running = true
                capture = ""
                scope.launch {
                    try {
                        capture = GlassesServiceHolder.transport?.activeImuDiagnostic() ?: "USB transport unavailable."
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        capture = "Active test error: ${e.message}"
                    } finally {
                        running = false
                        inventory = UsbImuProbe.inventory(context)
                    }
                }
            }) { Text(tr("Запустить тест IMU", "Start 5-second IMU test", "Mula ujian IMU 5 saat")) }
        }
        GlassCard(title = tr("Отслеживание головы", "Live Head Tracking (experimental)", "Penjejakan kepala (eksperimen)")) {
            Text(tr("Держите очки неподвижно до калибровки. Затем медленно поворачивайте. Оси и единицы предварительные.",
                "Keep glasses still until calibrated, then rotate slowly. Relative sensor axes and units are provisional. Yaw may drift.",
                "Pastikan cermin mata statik sehingga penentukuran selesai, kemudian putarkan perlahan. Paksi relatif dan unit masih sementara. Yaw boleh hanyut."))
            Button(enabled = !running, onClick = {
                running = true
                capture = ""
                poseFlow.value = null
                scope.launch {
                    try {
                        capture = GlassesServiceHolder.transport?.activeImuDiagnostic(20000L) { poseFlow.value = it } ?: "USB transport unavailable."
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        capture = "Tracking error: ${e.message}"
                    } finally {
                        running = false
                        inventory = UsbImuProbe.inventory(context)
                    }
                }
            }) { Text(tr("Тест 20 секунд", "Start 20-second tracking", "Mula penjejakan 20 saat")) }
            pose?.let { p ->
                Text(if (p.ready) tr("Готово", "Tracking — calibrated", "Penjejakan — ditentukur") else tr("Не двигайте очки", "Keep glasses still — calibrating", "Jangan gerakkan cermin mata — menentukur"))
                Text("Samples: ${p.count}")
                Text(String.format(java.util.Locale.US, "Accel: %.3f / %.3f / %.3f\nGyro: %.3f / %.3f / %.3f", p.ax,p.ay,p.az,p.gx,p.gy,p.gz), fontFamily = FontFamily.Monospace)
                if (p.ready) Text(String.format(java.util.Locale.US, "Yaw: %+.1f°\nPitch: %+.1f°\nRoll: %+.1f°", p.yaw,p.pitch,p.roll), style = MaterialTheme.typography.headlineSmall)
            }
        }
        GlassCard(title = tr("Захват пакетов", "Read-only packet capture", "Rakaman paket baca sahaja")) {
            if (inventory.targets.isEmpty()) Text(tr("Нет доступных входных USB-эндпоинтов.", "No eligible USB input endpoints detected.", "Tiada endpoint input USB yang sesuai dikesan."))
            inventory.targets.forEach { target ->
                Button(modifier = Modifier.fillMaxWidth(), enabled = !running, onClick = {
                    running = true
                    capture = ""
                    scope.launch {
                        try {
                            capture = GlassesServiceHolder.transport?.captureDiagnostic(target) ?: "USB transport unavailable."
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            capture = "Capture error: ${e.message}"
                        } finally {
                            running = false
                            inventory = UsbImuProbe.inventory(context)
                        }
                    }
                }) { Text(target.label) }
            }
            if (running) Text(tr("Запись...", "Capturing… keep the app open.", "Merakam… biarkan aplikasi terbuka."))
            if (capture.isNotBlank()) {
                SelectionContainer { Text(capture, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) }
            }
            Text(tr("Проверьте отчет перед отправкой; пакеты могут содержать идентификаторы устройства.",
                "Review the report before sharing; raw packets may contain device identifiers.",
                "Semak laporan sebelum berkongsi; paket mentah mungkin mengandungi pengecam peranti."))
            OutlinedButton(enabled = !running, onClick = {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("StarV USB report", inventory.report + "\n" + capture))
            }) { Text(tr("Копировать отчет", "Copy report", "Salin laporan")) }
        }
    }
}
