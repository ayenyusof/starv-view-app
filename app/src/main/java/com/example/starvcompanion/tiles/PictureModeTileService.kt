package com.example.starvcompanion.tiles

import com.example.starvcompanion.settings.tr

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.example.starvcompanion.glasses.GlassesServiceHolder
import com.example.starvcompanion.glasses.PictureMode
import com.example.starvcompanion.glasses.UsbGlassesTransport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Плитка «Режим картинки StarV» в шторке уведомлений: каждое нажатие —
 * следующий режим Dim → Movie → Pro → Dim → … (как в оригинале:
 * sv_hid_switch_display_style_mode 2/0/1).
 */
class PictureModeTileService : TileService() {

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
                t.connect()
                return@launch
            }
            val next = when (state.pictureMode) {
                PictureMode.DIM -> PictureMode.MOVIE
                PictureMode.MOVIE -> PictureMode.PRO
                PictureMode.PRO -> PictureMode.DIM
            }
            t.setPictureMode(next)
            updateTile()
        }
    }

    private fun updateTile() {
        val tile = qsTile ?: return
        val state = transport?.state?.value
        tile.state = if (state != null && state.connected) Tile.STATE_ACTIVE
        else Tile.STATE_INACTIVE
        tile.subtitle = when {
            state == null || !state.connected -> tr("нет связи", "No connection", "Tiada sambungan")
            else -> state.pictureMode.label
        }
        tile.updateTile()
    }
}
