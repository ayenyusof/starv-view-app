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
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.starvcompanion.settings.AppSettings
import com.example.starvcompanion.settings.ThemeMode
import com.example.starvcompanion.ui.components.GlassCard

/** Настройки приложения: тема (Monet: системная/светлая/тёмная/AMOLED). */
@Composable
fun SettingsScreen() {
    val theme by AppSettings.themeMode.collectAsState()

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        GlassCard(title = "Тема оформления") {
            Text(
                "Цвета подхватываются от системы (Material You): на Android 12+ " +
                    "приложение красится под акцент обоев вашего телефона.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                ThemeMode.entries.forEachIndexed { index, mode ->
                    SegmentedButton(
                        selected = theme == mode,
                        onClick = { AppSettings.setThemeMode(mode) },
                        shape = SegmentedButtonDefaults.itemShape(
                            index = index,
                            count = ThemeMode.entries.size,
                        ),
                        label = {
                            Text(
                                mode.label,
                                fontWeight = if (theme == mode)
                                    FontWeight.Bold else FontWeight.Normal,
                            )
                        },
                    )
                }
            }
            Text(
                when (theme) {
                    ThemeMode.SYSTEM -> "Светлая или тёмная — как в настройках телефона"
                    ThemeMode.LIGHT -> "Всегда светлая, системный акцент"
                    ThemeMode.DARK -> "Всегда тёмная, системный акцент"
                    ThemeMode.AMOLED -> "Чистый чёрный фон — для AMOLED-матриц"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        GlassCard(title = "О приложении") {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    "StarV View Control",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "v1.0",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                "Компаньон для Meizu StarV View по официальному HID-протоколу " +
                    "(libsv_hid.so из MYVU AR 2.40.51)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
