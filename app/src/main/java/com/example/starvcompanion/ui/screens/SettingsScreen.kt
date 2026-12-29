package com.example.starvcompanion.ui.screens

import androidx.compose.material3.RadioButton
import androidx.compose.ui.Alignment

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
        GlassCard(title = tr("Тема оформления", "Display theme", "Tema paparan")) {
            Text(
                tr("Цвета подхватываются от системы (Material You): на Android 12+ ", "Colours follow the system (Material You): on Android 12+, ", "Warna mengikut sistem (Material You): pada Android 12+, ") +
                    tr("приложение красится под акцент обоев вашего телефона.", "the app uses your phone wallpaper accent.", "aplikasi menggunakan warna aksen kertas dinding telefon."),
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
                    ThemeMode.SYSTEM -> tr("Светлая или тёмная — как в настройках телефона", "Light or dark, matching phone settings", "Cerah atau gelap, mengikut tetapan telefon")
                    ThemeMode.LIGHT -> tr("Всегда светлая, системный акцент", "Always light, with system accent", "Sentiasa cerah, dengan aksen sistem")
                    ThemeMode.DARK -> tr("Всегда тёмная, системный акцент", "Always dark, with system accent", "Sentiasa gelap, dengan aksen sistem")
                    ThemeMode.AMOLED -> tr("Чистый чёрный фон — для AMOLED-матриц", "Pure black background for AMOLED panels", "Latar hitam tulen untuk panel AMOLED")
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        GlassCard(title = tr("Язык приложения", "App language", "Bahasa aplikasi")) {
            listOf("en" to "English", "ms" to "Bahasa Melayu", "ru" to "Русский").forEach { (code, name) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = AppSettings.language == code,
                        onClick = { AppSettings.changeLanguage(code) })
                    Text(name)
                }
            }
        }

        GlassCard(title = tr("О приложении", "About app", "Perihal aplikasi")) {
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
                    "v1.1-local",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                tr("Компаньон для Meizu StarV View по официальному HID-протоколу ", "Companion for Meizu StarV View using the official HID protocol ", "Aplikasi pendamping Meizu StarV View menggunakan protokol HID rasmi ") +
                    "(libsv_hid.so из MYVU AR 2.40.51)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
