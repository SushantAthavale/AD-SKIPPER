package com.example.ytskipper

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

class SkipTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        applyState(SkipService.isEnabled(this))
    }

    override fun onClick() {
        super.onClick()
        if (SkipService.isEnabled(this)) {
            Prefs.setEnabled(this, false)
            Prefs.clearSnooze(this)
            Prefs.setAlertSnooze(this, false)
            val off = SkipService.turnOff()
            applyState(if (off) false else SkipService.isEnabled(this))
        } else {
            Prefs.setEnabled(this, true)
            SkipService.setComponentEnabled(this, true)
            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (Build.VERSION.SDK_INT >= 34) {
                val pi = PendingIntent.getActivity(
                    this, 30, intent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
                startActivityAndCollapse(pi)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
            applyState(false)
        }
    }

    private fun applyState(on: Boolean) {
        val tile = qsTile ?: return
        tile.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "AD SKIPPER"
        if (Build.VERSION.SDK_INT >= 29) tile.subtitle = if (on) "On" else "Off"
        tile.icon = Icon.createWithResource(this, R.drawable.ic_notify)
        tile.updateTile()
    }
}
