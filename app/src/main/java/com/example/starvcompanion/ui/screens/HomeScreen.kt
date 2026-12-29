package com.example.starvcompanion.ui.screens

import com.example.starvcompanion.settings.tr

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.starvcompanion.glasses.GlassesViewModel
import com.example.starvcompanion.glasses.PictureMode
import com.example.starvcompanion.glasses.UsbGlassesTransport
import com.example.starvcompanion.ui.components.GlassCard
import com.example.starvcompanion.ui.components.PillButton
import com.example.starvcompanion.ui.components.StatusBadge

/** Главный экран: статус устройства + быстрые действия + управление. */
@Composable
fun HomeScreen(vm: GlassesViewModel, onOpenSettings: () -> Unit, onOpenDeviceInfo: () -> Unit) {
    val state by vm.state.collectAsState()

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // ── Заголовок + настройки приложения
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                tr("Очки", "Glasses", "Cermin mata"),
                Modifier.weight(1f),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Black,
            )
            IconButton(onClick = onOpenSettings) {
                Icon(
                    Icons.Filled.Settings,
                    contentDescription = tr("Настройки приложения", "App settings", "Tetapan aplikasi"),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // ── Карточка подключения
        GlassCard {
            var editingName by remember { mutableStateOf(false) }
            var nameText by remember(state.deviceName) { mutableStateOf(state.deviceName) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.Usb,
                    contentDescription = null,
                    tint = if (state.connected)
                        MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outline,
                )
                Spacer(Modifier.padding(4.dp))
                Column(Modifier.weight(1f)) {
                    if (editingName) {
                        OutlinedTextField(
                            value = nameText,
                            onValueChange = { nameText = it.take(30) },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.headlineSmall,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        Text(
                            state.deviceName,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Text(
                        "modelId ${state.modelId} · ${state.deviceInfo.panel}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                // Карандаш → режим редактирования имени; галочка → сохранить
                if (editingName) {
                    IconButton(
                        onClick = {
                            vm.setDeviceName(nameText) { ok ->
                                if (ok) editingName = false
                            }
                        },
                        enabled = nameText.isNotBlank(),
                    ) {
                        Icon(
                            Icons.Filled.Check,
                            contentDescription = tr("Сохранить имя", "Save name", "Simpan nama"),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                } else {
                    IconButton(
                        onClick = {
                            nameText = state.deviceName
                            editingName = true
                        },
                        enabled = state.connected,
                    ) {
                        Icon(
                            Icons.Filled.Edit,
                            contentDescription = tr("Переименовать очки", "Rename glasses", "Namakan semula cermin mata"),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StatusBadge(
                    if (state.connected) tr("USB подключён", "USB connected", "USB disambungkan") else tr("Отключено", "Disconnected", "Terputus"),
                    active = state.connected,
                )
                StatusBadge(
                    if (vm.hidAvailable) "USB HID" else tr("HID недоступен", "HID unavailable", "HID tidak tersedia"),
                    active = vm.hidAvailable,
                )
                StatusBadge(
                    if (state.arSpaceActive) "AR Space" else "Mirroring",
                    // Mirroring — реальный текущий режим (DP alt mode),
                    // подсвечиваем пока очки подключены
                    active = state.arSpaceActive || state.connected,
                )
            }
            if (!state.connected) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    PillButton(
                        onClick = vm::connect,
                        modifier = Modifier.weight(1f),
                        text = { Text(tr("Подключить", "Connect", "Sambung")) },
                    )
                    PillButton(
                        onClick = vm::refreshStatus,
                        modifier = Modifier.weight(1f),
                        container = MaterialTheme.colorScheme.surfaceContainerHighest,
                        content = MaterialTheme.colorScheme.onSurfaceVariant,
                        text = { Text(tr("Обновить", "Refresh", "Muat semula")) },
                    )
                }
                Spacer(Modifier.height(4.dp))
            } else {
                PillButton(
                    onClick = vm::refreshStatus,
                    container = MaterialTheme.colorScheme.surfaceContainerHighest,
                    content = MaterialTheme.colorScheme.onSurfaceVariant,
                    text = { Text(tr("Обновить", "Refresh", "Muat semula")) },
                )
            }
        }

        // ── Быстрая яркость
        GlassCard(title = tr("Яркость", "Brightness", "Kecerahan")) {
            Text(
                "${state.brightnessLeft}%",
                style = MaterialTheme.typography.displayMedium,
                fontWeight = FontWeight.Black,
            )
            Slider(
                value = state.brightnessLeft.toFloat(),
                onValueChange = { vm.setBothBrightness(it.toInt()) },
                valueRange = UsbGlassesTransport.MIN_BRIGHTNESS_PCT.toFloat()..100f,
                enabled = state.connected,
            )
        }

        // ── Режим картинки
        GlassCard(title = tr("Режим картинки", "Picture mode", "Mod paparan")) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                PictureMode.entries.forEachIndexed { index, mode ->
                    SegmentedButton(
                        selected = state.pictureMode == mode,
                        onClick = { vm.setPictureMode(mode) },
                        shape = SegmentedButtonDefaults.itemShape(
                            index = index,
                            count = PictureMode.entries.size,
                        ),
                        enabled = state.connected,
                        label = {
                            Text(
                                mode.label,
                                fontWeight = if (state.pictureMode == mode)
                                    FontWeight.Bold else FontWeight.Normal,
                            )
                        },
                    )
                }
            }
        }

        // ── 3D режим
        GlassCard(title = tr("3D режим", "3D mode", "Mod 3D")) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("3D (side-by-side)", style = MaterialTheme.typography.bodyLarge)
                Switch(
                    checked = state.stereo3d,
                    onCheckedChange = vm::set3D,
                    enabled = state.connected,
                )
            }
        }

        // ── Авто-сон
        GlassCard(title = tr("Авто-сон", "Auto sleep", "Tidur automatik")) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    tr("Глубокий сон", "Deep sleep", "Tidur nyenyak"),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    if (state.deepSleepDisabled) tr("выкл", "Off", "Mati")
                    else tr("${state.sleepTimeoutSec} с", "${state.sleepTimeoutSec} s", "${state.sleepTimeoutSec} s"),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Switch(
                    checked = !state.deepSleepDisabled,
                    onCheckedChange = vm::setDeepSleepEnabled,
                    enabled = state.connected,
                )
            }
            if (!state.deepSleepDisabled) {
                Slider(
                    value = state.sleepTimeoutSec.toFloat(),
                    onValueChange = { vm.setSleepTimeout((it / 5 * 5).toInt().coerceAtLeast(5)) },
                    valueRange = 5f..120f,
                    enabled = state.connected,
                )
            } else {
                Text(
                    tr("Сон отключён: выставлен максимальный таймаут", "Sleep disabled: maximum timeout set", "Tidur dinyahaktifkan: tempoh maksimum ditetapkan"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                tr("Очки засыпают через это время после снятия (proximity-сенсор). ", "Glasses sleep after this delay when removed (proximity sensor). ", "Cermin mata memasuki mod tidur selepas tempoh ini apabila ditanggalkan (sensor jarak). ") +
                    tr("Сейчас: ${if (state.worn) "надеты" else "сняты"}", "Now: ${if (state.worn) "worn" else "removed"}", "Kini: ${if (state.worn) "dipakai" else "ditanggalkan"}"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    tr("Неглубокий сон", "Light sleep", "Tidur ringan"),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    if (state.shallowSleepDisabled) tr("выкл", "Off", "Mati")
                    else tr("${state.deviceInfo.shallowSleepSec} с", "${state.deviceInfo.shallowSleepSec} s", "${state.deviceInfo.shallowSleepSec} s"),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Switch(
                    checked = !state.shallowSleepDisabled,
                    onCheckedChange = vm::setShallowSleepEnabled,
                    enabled = state.connected,
                )
            }
            if (!state.shallowSleepDisabled) {
                Slider(
                    value = state.deviceInfo.shallowSleepSec.toFloat(),
                    onValueChange = {
                        vm.setShallowSleepTimeout((it / 5 * 5).toInt().coerceAtLeast(5))
                    },
                    valueRange = 5f..120f,
                    enabled = state.connected,
                )
            } else {
                Text(
                    tr("Сон отключён: выставлен максимальный таймаут", "Sleep disabled: maximum timeout set", "Tidur dinyahaktifkan: tempoh maksimum ditetapkan"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                tr("Быстрое засыпание панели с мгновенным пробуждением — ", "Quick panel sleep with instant wake-up — ", "Panel tidur dengan cepat dan diaktifkan serta-merta — ") +
                    tr("отдельно от глубокого сна", "separate from deep sleep", "berasingan daripada tidur nyenyak"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // ── Об устройстве — полный паспорт
        GlassCard(title = tr("Об устройстве", "About device", "Maklumat peranti")) {
            PillButton(
                onClick = onOpenDeviceInfo,
                modifier = Modifier.fillMaxWidth(),
                container = MaterialTheme.colorScheme.secondaryContainer,
                content = MaterialTheme.colorScheme.onSecondaryContainer,
                text = { Text(tr("Вся информация об устройстве", "All device information", "Semua maklumat peranti")) },
            )
        }
    }
}
