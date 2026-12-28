package app.receptor.broker

import app.receptor.uikit.check.DeviceCheckRun
import android.app.Instrumentation
import android.os.Bundle
import kotlinx.coroutines.runBlocking

class ConnectionRecordsInstrumentation : Instrumentation() {
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        waitForIdleSync()
        val app = targetContext.applicationContext as BrokerApp
        val run = DeviceCheckRun(this)
        runBlocking {
            run.check("Geofences") { check(GeofenceChecks.verify(app) == 3) }
            run.check("File links") { check(FileLinkChecks.verify(app) == 6) }
            run.check("Share claims") { check(ShareClaimChecks.verify(app) == 3) }
            run.check("Held links") { check(HeldLinkChecks.verify(app) == 5) }
            run.check("Activity items") { check(ActivityItemChecks.verify(app) == 5) }
            run.check("Connection records") { check(ConnectionRecordsChecks.verify(app) == 7) }
        }
        run.finish()
    }
}
