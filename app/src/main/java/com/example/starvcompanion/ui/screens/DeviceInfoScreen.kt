package com.example.starvcompanion.ui.screens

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
        GlassCard(title = "Идентификация") {
            InfoRow("Имя", state.deviceName)
            InfoRow("Модель (HID)", info.model)
            InfoRow("modelId", state.modelId)
            InfoRow("Серийный номер", info.sn)
        }

        GlassCard(title = "Прошивки") {
            InfoRow("MCU APP", info.mcuAppVersion)
            InfoRow("MCU Boot", info.mcuBootVersion)
            InfoRow("AI DSP", info.aiDspVersion)
            InfoRow("Активация", info.activateState.toString())
        }

        GlassCard(title = "Дисплей") {
            InfoRow("Панель", info.panel)
            InfoRow("Частоты", info.refreshRates)
            InfoRow("Разрешение (HID)", info.resolution.toString())
            InfoRow("Скважность (duty)", info.duty.toString())
            InfoRow("Стерео 3D", if (state.stereo3d) "включён (SBS)" else "выключен (2D)")
            InfoRow("Режим картинки", state.pictureMode.label)
            InfoRow("Яркость", "${state.brightnessLeft}% (уровень ${state.brightnessLeft / 10 + 1}/10)")
        }

        GlassCard(title = "Датчики и сон") {
            InfoRow("IMU", "${info.imuFrequencyHz} Гц")
            InfoRow("Надевание", if (state.worn) "надеты" else "сняты")
            InfoRow("Авто-сон", "${state.sleepTimeoutSec} с")
            InfoRow("Неглубокий сон", "${info.shallowSleepSec} с")
        }

        GlassCard(title = "Калибровка IMU") {
            Text(
                info.calibration.ifBlank { "Калибровочные данные ещё не получены" },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // ── Консоль очков (те же события, что на экране тачпада)
        GlassCard(title = "Консоль очков") {
            if (state.eventLog.isEmpty()) {
                Text(
                    "— пусто —",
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
