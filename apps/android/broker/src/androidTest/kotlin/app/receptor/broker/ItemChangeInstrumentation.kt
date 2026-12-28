package app.receptor.broker

import android.Manifest
import android.app.Instrumentation
import android.os.Bundle
import app.receptor.uikit.check.DeviceCheckRun

class ItemChangeInstrumentation : Instrumentation() {
    private val run = DeviceCheckRun(this)

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        waitForIdleSync()
        val app = targetContext.applicationContext as BrokerApp
        run.check("changing is refused until Android allows it") { ContactChangeChecks.verifyRefusedWithoutAccess(app) }
        listOf(
            Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS, Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR,
        ).forEach { uiAutomation.grantRuntimePermission(targetContext.packageName, it) }
        run.check("contacts") { ContactChangeChecks.verify(app) }
        run.check("events") { CalendarChangeChecks.verify(app) }
        run.finish()
    }
}
