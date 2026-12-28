package app.receptor.broker

import receptor.core.events.EventKind
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import receptor.core.android.BootInput

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (BootInput.parse(intent.action, Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED)) {
            BootInput.IGNORE -> Unit
            BootInput.BOOT -> {
                BrokerApp.of(context).events.record(EventKind.BOOT)
                BrokerService.start(context)
            }
            BootInput.REPLACED -> BrokerService.start(context)
        }
    }
}
