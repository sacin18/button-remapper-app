package com.pixel.buttonremapper.service

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.pixel.buttonremapper.data.MappingRepository

/**
 * Pixel Quick Settings tile allowing instant one-tap pause/resume of button remapping.
 */
class RemapperTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onClick() {
        super.onClick()
        val current = MappingRepository.getSettings(this)
        val nextEnabled = !current.masterEnabled
        MappingRepository.setMasterEnabled(this, nextEnabled)
        MappingRepository.recordEvent(
            if (nextEnabled) "Resumed via Quick Settings tile" else "Paused via Quick Settings tile"
        )
        refreshTile()
    }

    private fun refreshTile() {
        val tile = qsTile ?: return
        val enabled = MappingRepository.getSettings(this).masterEnabled
        val connected = MappingRepository.isAccessibilityServiceConnected
        tile.label = "Button Remapper"
        tile.state = when {
            !connected -> Tile.STATE_UNAVAILABLE
            enabled -> Tile.STATE_ACTIVE
            else -> Tile.STATE_INACTIVE
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            tile.subtitle = when {
                !connected -> "Service off"
                enabled -> "Active"
                else -> "Paused"
            }
        }
        tile.updateTile()
    }
}
