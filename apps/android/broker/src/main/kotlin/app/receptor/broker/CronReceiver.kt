package app.receptor.broker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class CronReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        BrokerApp.of(context).triggers.fireDue()
    }
}
