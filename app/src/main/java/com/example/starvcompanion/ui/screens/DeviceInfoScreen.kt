package com.example.starvcompanion.ui.screens

import com.example.starvcompanion.settings.tr

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.starvcompanion.glasses.GlassesViewModel
import com.example.starvcompanion.ui.components.GlassCard

/**
 * Полный паспорт устройства: всё, что отдают очки по HID
 * (svHidGetSn/Model/версии/IMU/калибровка…).
 */
@Composable
fun DeviceInfoScreen(vm: GlassesViewModel) {
    val state by vm.state.collectAsState()
    val info = state.deviceInfo

    // Нативные кэши (SN/версии/калибровка) заполняются асинхронно после
    // svHidStart — перечитываем при каждом входе на экран
    LaunchedEffect(Unit) { vm.refreshDeviceInfo() }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        GlassCard(title = tr("Идентификация", "Identification", "Pengenalan")) {
            InfoRow(tr("Имя", "Name", "Nama"), state.deviceName)
            InfoRow(tr("Модель (HID)", "Model (HID)", "Model (HID)"), info.model)
            InfoRow("modelId", state.modelId)
            InfoRow(tr("Серийный номер", "Serial number", "Nombor siri"), info.sn)
        }

        GlassCard(title = tr("Прошивки", "Firmware", "Perisian tegar")) {
            InfoRow("MCU APP", info.mcuAppVersion)
            InfoRow("MCU Boot", info.mcuBootVersion)
            InfoRow("AI DSP", info.aiDspVersion)
            InfoRow(tr("Активация", "Activation", "Pengaktifan"), info.activateState.toString())
        }

        GlassCard(title = tr("Дисплей", "Display", "Paparan")) {
            InfoRow(tr("Панель", "Panel", "Panel"), info.panel)
            InfoRow(tr("Частоты", "Refresh rates", "Kadar segar semula"), info.refreshRates)
            InfoRow(tr("Разрешение (HID)", "Resolution (HID)", "Resolusi (HID)"), info.resolution.toString())
            InfoRow(tr("Скважность (duty)", "Duty cycle", "Kitar tugas"), info.duty.toString())
            InfoRow(tr("Стерео 3D", "Stereo 3D", "Stereo 3D"), if (state.stereo3d) tr("включён (SBS)", "Enabled (SBS)", "Aktif (SBS)") else tr("выключен (2D)", "Disabled (2D)", "Tidak aktif (2D)"))
            InfoRow(tr("Режим картинки", "Picture mode", "Mod paparan"), state.pictureMode.label)
            InfoRow(tr("Яркость", "Brightness", "Kecerahan"), tr("${state.brightnessLeft}% (уровень ${state.brightnessLeft / 10 + 1}/10)", "${state.brightnessLeft}% (level ${state.brightnessLeft / 10 + 1}/10)", "${state.brightnessLeft}% (tahap ${state.brightnessLeft / 10 + 1}/10)"))
        }

        GlassCard(title = tr("Датчики и сон", "Sensors and sleep", "Sensor dan tidur")) {
            InfoRow("IMU", tr("${info.imuFrequencyHz} Гц", "${info.imuFrequencyHz} Hz", "${info.imuFrequencyHz} Hz"))
            InfoRow(tr("Надевание", "Wearing status", "Status pemakaian"), if (state.worn) tr("надеты", "Worn", "Dipakai") else tr("сняты", "Removed", "Ditanggalkan"))
            InfoRow(tr("Авто-сон", "Auto sleep", "Tidur automatik"), tr("${state.sleepTimeoutSec} с", "${state.sleepTimeoutSec} s", "${state.sleepTimeoutSec} s"))
            InfoRow(tr("Неглубокий сон", "Light sleep", "Tidur ringan"), tr("${info.shallowSleepSec} с", "${info.shallowSleepSec} s", "${info.shallowSleepSec} s"))
        }

        GlassCard(title = tr("Калибровка IMU", "IMU calibration", "Penentukuran IMU")) {
            Text(
                info.calibration.ifBlank { tr("Калибровочные данные ещё не получены", "Calibration data not yet received", "Data penentukuran belum diterima") },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // ── Консоль очков (те же события, что на экране тачпада)
        GlassCard(title = tr("Консоль очков", "Glasses console", "Konsol cermin mata")) {
            if (state.eventLog.isEmpty()) {
                Text(
                    tr("— пусто —", "— empty —", "— kosong —"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                state.eventLog.take(15).forEach { line ->
                    Text(
                        line,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun InfoRow(key: String, value: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            key,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
        )
    }
}
