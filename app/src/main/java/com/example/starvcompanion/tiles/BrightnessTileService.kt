package com.example.starvcompanion.tiles

import com.example.starvcompanion.settings.tr

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.example.starvcompanion.glasses.GlassesServiceHolder
import com.example.starvcompanion.glasses.UsbGlassesTransport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Плитка «Яркость StarV» в шторке уведомлений: каждое нажатие —
 * следующий уровень яркости 10% → 30% → 60% → 100% → 10% → …
 * (0% невозможен: HID-протокол очков принимает уровни 1..10.)
 * Если очки не подключены, нажатие пытается подключить.
 */
class BrightnessTileService : TileService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val transport: UsbGlassesTransport?
        get() = GlassesServiceHolder.transport

    override fun onStartListening() {
        super.onStartListening()
        updateTile()
    }

    override fun onClick() {
        super.onClick()
        val t = transport ?: return
        scope.launch {
            val state = t.state.value
            if (!state.connected) {
                // очки воткнуты, но HID-сессии нет — пробуем поднять
                t.connect()
                return@launch
            }
            // Уровни HID: 1..10 → проценты 10..100. После 100% — снова 10%.
            val next = when {
                state.brightnessLeft < 30 -> 30
                state.brightnessLeft < 60 -> 60
                state.brightnessLeft < 100 -> 100
                else -> 10
            }
            t.setBothBrightness(next)
            updateTile()
        }
    }

    private fun updateTile() {
        val tile = qsTile ?: return
        val state = transport?.state?.value
        tile.state = when {
            state == null || !state.connected -> Tile.STATE_INACTIVE
            state.brightnessLeft > 0 -> Tile.STATE_ACTIVE
            else -> Tile.STATE_INACTIVE
        }
        tile.subtitle = when {
            state == null || !state.connected -> tr("нет связи", "No connection", "Tiada sambungan")
            else -> "${state.brightnessLeft}%"
        }
        tile.updateTile()
    }
}
