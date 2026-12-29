package com.example.starvcompanion.ui.screens

import com.example.starvcompanion.settings.tr

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.starvcompanion.glasses.Gesture
import com.example.starvcompanion.glasses.GlassesViewModel
import com.example.starvcompanion.ui.components.GlassCard
import kotlin.math.abs

/** Тачпад: обучение жестам + живая зона ввода «телефон как тачпад очков». */
@Composable
fun TouchpadScreen(vm: GlassesViewModel) {
    val state by vm.state.collectAsState()
    var flash by remember { mutableStateOf<Gesture?>(null) }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        GlassCard(title = tr("Жесты тачпада", "Touchpad gestures", "Gerak isyarat pad sentuh")) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(180.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                userScrollEnabled = false,
            ) {
                items(Gesture.entries.toList()) { gesture ->
                    GestureCard(gesture, highlighted = flash == gesture)
                }
            }
        }

        GlassCard(title = tr("Тачпад (телефон → очки)", "Touchpad (phone → glasses)", "Pad sentuh (telefon → cermin mata)")) {
            Text(
                tr("Води пальцем по площадке: жесты распознаются и отправляются очкам ", "Move your finger across the pad: gestures are recognised and sent to the glasses ", "Gerakkan jari pada pad: gerak isyarat dikenal pasti dan dihantar ke cermin mata ") +
                    tr("как HID-события, как экран телефона в режиме Touchpad у StarV View.", "as HID events, like the phone screen in StarV View touchpad mode.", "sebagai peristiwa HID, seperti skrin telefon dalam mod pad sentuh StarV View."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TouchSurface(
                enabled = state.connected,
                onGesture = { gesture ->
                    flash = gesture
                    vm.sendGesture(gesture)
                },
            )
            Text(
                tr("Консоль очков", "Glasses console", "Konsol cermin mata"),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
            ) {
                Column(Modifier.padding(12.dp)) {
                    if (state.eventLog.isEmpty()) {
                        Text(tr("— пусто —", "— empty —", "— kosong —"), style = MaterialTheme.typography.bodySmall)
                    } else {
                        state.eventLog.take(6).forEach { line ->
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
    }
}

@Composable
private fun GestureCard(gesture: Gesture, highlighted: Boolean) {
    val scale by animateFloatAsState(
        targetValue = if (highlighted) 1.06f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "gestureScale",
    )
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (highlighted)
            MaterialTheme.colorScheme.primaryContainer
        else MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = Modifier
            .height(85.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
    ) {
        Column(
            Modifier.padding(12.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(gesture.name, style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold)
            Text(
                gesture.display.substringAfter("· "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun TouchSurface(
    enabled: Boolean,
    onGesture: (Gesture) -> Unit,
) {
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.98f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "touchScale",
    )
    var dragAccum by remember { mutableStateOf(Offset.Zero) }

    Box(
        Modifier
            .fillMaxWidth()
            .height(230.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = if (enabled) 1f else 0.4f
            }
            .background(
                if (pressed) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceContainerHighest,
                CircleShape,
            )
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures(
                    onTap = {
                        pressed = false
                        onGesture(Gesture.TAP)
                    },
                    onDoubleTap = {
                        pressed = false
                        onGesture(Gesture.DOUBLE_TAP)
                    },
                    onLongPress = {
                        pressed = false
                        onGesture(Gesture.LONG_PRESS)
                    },
                    onPress = {
                        pressed = true
                        dragAccum = Offset.Zero
                        tryAwaitRelease()
                        pressed = false
                    },
                )
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectDragGestures(
                    onDragStart = { dragAccum = Offset.Zero },
                    onDrag = { change, amount ->
                        change.consume()
                        dragAccum += amount
                    },
                    onDragEnd = {
                        val dx = dragAccum.x
                        val dy = dragAccum.y
                        if (abs(dx) > 60f || abs(dy) > 60f) {
                            val gesture = when {
                                abs(dx) > abs(dy) ->
                                    if (dx > 0) Gesture.SWIPE_RIGHT else Gesture.SWIPE_LEFT
                                else ->
                                    if (dy > 0) Gesture.SWIPE_DOWN else Gesture.SWIPE_UP
                            }
                            onGesture(gesture)
                        }
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                if (enabled) tr("Площадка ввода", "Input area", "Kawasan input") else tr("Подключи очки", "Connect the glasses", "Sambungkan cermin mata"),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                tr("тап · двойной тап · удержание · свайпы", "tap · double tap · hold · swipe", "ketik · ketik dua kali · tahan · leret"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
