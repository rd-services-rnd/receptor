package app.receptor.broker

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

class KillSwitchTile : TileService() {
    override fun onTileAdded() {
        val app = BrokerApp.of(this)
        app.prefs.setupTileAdded = true
        app.changed()
    }

    override fun onStartListening() = update()

    override fun onClick() {
        val app = BrokerApp.of(this)
        if (app.access.isPaused()) {
            val intent = Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            unlockAndRun {
                startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
            }
        } else {
            app.pause("Quick Settings")
        }
        update()
    }

    private fun update() {
        val tile = qsTile ?: return
        val paused = BrokerApp.of(this).access.isPaused()
        tile.state = if (paused) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE
        tile.label = "Receptor"
        tile.subtitle = if (paused) "Paused" else "On"
        tile.stateDescription = if (paused) "Paused" else "On"
        tile.updateTile()
    }

    companion object {
        fun refresh(context: Context) {
            BrokerLog.runOrLetRecorderHandleFailure("Quick Settings tile refresh failed") { requestListeningState(context, ComponentName(context, KillSwitchTile::class.java)) }
        }
    }
}
