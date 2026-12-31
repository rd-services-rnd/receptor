package app.receptor.broker

import android.app.ForegroundServiceStartNotAllowedException
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent

object ServiceStartChecks {
    fun verify(app: BrokerApp): Int {
        val starts = listOf<(Context) -> Unit>(
            { BootReceiver().onReceive(it, Intent(Intent.ACTION_BOOT_COMPLETED)) },
            { BootReceiver().onReceive(it, Intent(Intent.ACTION_MY_PACKAGE_REPLACED)) },
            { BrokerService.start(it) },
        )
        for (start in starts) {
            val refusing = RefusingContext(app)
            start(refusing)
            check(refusing.refusals == 1) { "The service start was not asked for once" }
        }
        return starts.size
    }

    private class RefusingContext(app: BrokerApp) : ContextWrapper(app) {
        var refusals = 0

        override fun startForegroundService(service: Intent): ComponentName? {
            refusals++
            throw ForegroundServiceStartNotAllowedException("Refused by this check")
        }
    }
}
