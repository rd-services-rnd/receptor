package app.receptor.module.places

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import receptor.core.catchAndRecordFailure

class PlacesReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        PlacesLog::recordFailure.catchAndRecordFailure("Invalid Places event") {
            PlacesWatch.deliver(intent)
        }
    }
}
