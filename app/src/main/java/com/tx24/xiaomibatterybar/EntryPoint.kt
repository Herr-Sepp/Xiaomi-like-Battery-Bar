package com.tx24.xiaomibatterybar

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import org.kodein.di.DIAware
import org.kodein.di.android.closestDI
import org.kodein.di.instance

class MainActivity : Activity(), DIAware {
    override val di by closestDI()
    val userSettings: UserSettings by instance()
    val serviceHandler: MainService.Handler by instance()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, R.string.request_overlay_permisson, Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        } else {
            if (intent.action == Intent.ACTION_MAIN) {
                userSettings.setBatteryBarEnabled(!userSettings.isBatteryBarEnabled())
            }
            serviceHandler.startService()
        }
        finish()
    }
}

class BatteryBarTileService : TileService(), DIAware {
    override val di by closestDI()
    val userSettings: UserSettings by instance()
    val serviceHandler: MainService.Handler by instance()

    override fun onStartListening() {
        super.onStartListening()
        val tile = qsTile ?: return
        tile.state = if (userSettings.isBatteryBarEnabled()) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.updateTile()
    }

    override fun onClick() {
        super.onClick()
        val context = applicationContext
        if (!Settings.canDrawOverlays(context)) {
            val intent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pendingIntent = android.app.PendingIntent.getActivity(context, 0, intent, android.app.PendingIntent.FLAG_IMMUTABLE)
                startActivityAndCollapse(pendingIntent)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
            return
        }

        val newState = !userSettings.isBatteryBarEnabled()
        userSettings.setBatteryBarEnabled(newState)
        qsTile.state = if (newState) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        qsTile.updateTile()
        serviceHandler.startService()
    }
}
