package com.example.starvcompanion.ui.screens

import com.example.starvcompanion.settings.tr

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Button
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.starvcompanion.glasses.DofMode
import com.example.starvcompanion.glasses.GlassesViewModel
import com.example.starvcompanion.ui.components.GlassCard
import com.example.starvcompanion.ui.components.PillButton
import com.example.starvcompanion.ui.components.StatusBadge

/** AR Space: вход/выход, DoF-режим, рецентр — с Canvas-визуализацией. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArSpaceScreen(vm: GlassesViewModel, onOpenImu: () -> Unit = {}, onOpenSpace: () -> Unit = {},
    onOpenDisplayExplorer: () -> Unit = {}, displayExplorerEnabled: Boolean = true, onOpenStereo: () -> Unit = {}, onOpenVr: (() -> Unit)? = null) {
    val state by vm.state.collectAsState()
    // AR Space/DoF работают только с системным XR-рантаймом Meizu/Flyme
    val xrUsable = vm.xrRuntimeAvailable

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(if(onOpenVr==null) "StarV Space v1.7.0" else "StarV Space v1.7.1",style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold)
        if(onOpenVr!=null) Button(onClick=onOpenVr,enabled=displayExplorerEnabled,modifier=Modifier.fillMaxWidth()){ Text("VR 3DoF Engine") }
        Button(onClick=onOpenStereo,enabled=displayExplorerEnabled,modifier=Modifier.fillMaxWidth()){ Text("Stereoscopic 3D Explorer") }
        Button(onClick=onOpenDisplayExplorer,enabled=displayExplorerEnabled,modifier=Modifier.fillMaxWidth()){
            Text("Virtual Display Explorer")
        }
        if(!displayExplorerEnabled)Text("Stop screen sharing in Workspace before starting diagnostics.",color=MaterialTheme.colorScheme.error)
        else Text(tr("Тест трёх отдельных дисплеев Android.", "Test three separate Android displays. No glasses required.", "Uji tiga paparan Android berasingan. Cermin mata tidak diperlukan."),style=MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick=onOpenSpace,modifier=Modifier.fillMaxWidth()){
            Text("Workspace — Single / Triple / Ultrawide")
        }
        OutlinedButton(onClick=onOpenImu,modifier=Modifier.fillMaxWidth()){
            Text("IMU Explorer")
        }

        // ── Большая кнопка входа
        GlassCard {
            Box(
                Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Filled.ViewInAr,
                        contentDescription = null,
                        modifier = Modifier.size(56.dp),
                        tint = if (state.arSpaceActive)
                            MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        if (state.arSpaceActive) tr("AR Space активен", "AR Space active", "AR Space aktif") else "AR Space",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Black,
                    )
                    Text(
                        if (state.arSpaceActive)
                            tr("Виртуальный экран закреплён в пространстве", "Virtual screen anchored in space", "Skrin maya ditetapkan dalam ruang")
                        else
                            tr("Экран телефона как 3DoF-панель перед глазами", "Phone screen as a 3DoF panel in front of you", "Skrin telefon sebagai panel 3DoF di hadapan anda"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(16.dp))
                    if (xrUsable) {
                        PillButton(
                            onClick = vm::toggleArSpace,
                            enabled = state.connected,
                            container = if (state.arSpaceActive)
                                MaterialTheme.colorScheme.errorContainer
                            else MaterialTheme.colorScheme.primary,
                            content = if (state.arSpaceActive)
                                MaterialTheme.colorScheme.onErrorContainer
                            else MaterialTheme.colorScheme.onPrimary,
                            text = {
                                Text(
                                    if (state.arSpaceActive) tr("Выйти в Mirroring", "Exit to Mirroring", "Keluar ke Mirroring") else tr("Войти в AR Space", "Enter AR Space", "Masuk AR Space"),
                                    fontWeight = FontWeight.Bold,
                                )
                            },
                        )
                    } else {
                        Text(
                            tr("AR Space требует системный XR-рантайм (Meizu/Flyme). ", "AR Space requires the system XR runtime (Meizu/Flyme). ", "AR Space memerlukan runtime XR sistem (Meizu/Flyme). ") +
                                tr("На этом телефоне он недоступен — как и в оригинальном MYVU AR.", "It is unavailable on this phone, as in the original MYVU AR.", "Ia tidak tersedia pada telefon ini, seperti dalam MYVU AR asal."),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(horizontal = 8.dp),
                        )
                    }
                }
            }
        }

        // ── Визуализация DoF
        GlassCard(title = tr("Режим Degrees of Freedom", "Degrees of freedom mode", "Mod darjah kebebasan")) {
            DofVisualizer(
                locked = state.dofMode == DofMode.LOCKED,
                active = state.arSpaceActive,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp),
            )
            Spacer(Modifier.height(4.dp))
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                DofMode.entries.forEachIndexed { index, mode ->
                    SegmentedButton(
                        selected = state.dofMode == mode,
                        onClick = { vm.setDofMode(mode) },
                        shape = SegmentedButtonDefaults.itemShape(
                            index = index,
                            count = DofMode.entries.size,
                        ),
                        enabled = xrUsable && state.connected && state.arSpaceActive,
                        label = { Text(mode.label) },
                    )
                }
            }
            if (!xrUsable) {
                Text(
                    tr("3DoF — это рендер на стороне телефона (DOFCtrlBinder системного ", "3DoF is rendered on the phone (DOFCtrlBinder of the system ", "3DoF dipaparkan oleh telefon (DOFCtrlBinder dalam runtime ") +
                        tr("OpenXR-рантайма), HID-командой он не переключается.", "OpenXR runtime); it cannot be switched by a HID command.", "OpenXR sistem); ia tidak boleh ditukar melalui arahan HID."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatusBadge(
                    if (state.dofMode == DofMode.LOCKED) tr("3DoF · экран закреплён", "3DoF · screen anchored", "3DoF · skrin ditetapkan") else "0DoF",
                    active = state.arSpaceActive,
                )
                StatusBadge(
                    if (state.viewPointOk) tr("Взгляд откалиброван", "View calibrated", "Pandangan ditentukur") else tr("Требуется рецентр", "Recenter required", "Perlu pusatkan semula"),
                    active = state.viewPointOk,
                )
            }
        }

        // ── Калибровка
        GlassCard(title = tr("Калибровка взгляда", "View calibration", "Penentukuran pandangan")) {
            Text(
                tr("Смотри прямо перед собой и нажми «Скорректировать» — виртуальный экран ", "Look straight ahead and tap Recenter — the virtual screen ", "Pandang lurus dan tekan Pusatkan semula — skrin maya ") +
                    tr("встанет по центру. Долгое нажатие на тачпаде телефона — сброс луча.", "will be centered. Long-press the phone touchpad to reset the ray.", "akan dipusatkan. Tekan lama pada pad sentuh telefon untuk menetapkan semula sinar."),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PillButton(
                    onClick = vm::resetViewPoint,
                    enabled = state.connected,
                    container = MaterialTheme.colorScheme.secondaryContainer,
                    content = MaterialTheme.colorScheme.onSecondaryContainer,
                    text = {
                        Icon(
                            Icons.Filled.CenterFocusStrong,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.padding(3.dp))
                        Text(tr("Скорректировать", "Recenter", "Pusatkan semula"))
                    },
                )
            }
        }
    }
}

/**
 * Мини-схема: голова (круг) и виртуальный экран (пилюля).
 * LOCKED — экран стоит на месте, голова качается; FOLLOW — экран ходит за головой.
 */
@Composable
private fun DofVisualizer(locked: Boolean, active: Boolean, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "dof")
    val headSway by transition.animateFloat(
        initialValue = -14f,
        targetValue = 14f,
        animationSpec = infiniteRepeatable(
            animation = tween(2200, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "headSway",
    )
    // экран догоняет голову пружиной только в FOLLOW
    val screenSway by animateFloatAsState(
        targetValue = if (locked) 0f else headSway,
        animationSpec = spring(
            dampingRatio = if (locked) Spring.DampingRatioNoBouncy
            else Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessLow,
        ),
        label = "screenSway",
    )

    Canvas(modifier) {
        val w = size.width
        val h = size.height
        drawRoundRect(
            color = Color(0xFF10141A),
            cornerRadius = CornerRadius(28f, 28f),
        )
        val swayPx = headSway * (w / 200f)

        // голова
        drawCircle(
            color = Color(0xFF3A4450),
            radius = h * 0.16f,
            center = Offset(w / 2 + swayPx, h * 0.62f),
            style = Stroke(width = 5f),
        )
        drawCircle(
            color = Color(0xFF3A4450).copy(alpha = 0.4f),
            radius = h * 0.10f,
            center = Offset(w / 2 + swayPx, h * 0.62f),
        )
        // экран
        val screenOffset = if (locked) 0f else screenSway * (w / 200f)
        drawRoundRect(
            color = if (active) Color(0xFF7EF0D4) else Color(0xFF54606E),
            topLeft = Offset(
                w / 2 - w * 0.28f + screenOffset,
                h * 0.16f,
            ),
            size = Size(w * 0.56f, h * 0.34f),
            cornerRadius = CornerRadius(22f, 22f),
        )
        // линия взгляда
        drawLine(
            color = Color(0xFFC5B8FF).copy(alpha = 0.7f),
            start = Offset(w / 2 + swayPx, h * 0.62f),
            end = Offset(w / 2 + screenOffset, h * 0.5f),
            strokeWidth = 4f,
        )
    }
}
