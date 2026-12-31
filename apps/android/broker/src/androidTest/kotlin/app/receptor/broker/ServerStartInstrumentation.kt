package app.receptor.broker

import android.app.Instrumentation
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import app.receptor.uikit.check.DeviceCheckRun

class ServerStartInstrumentation : Instrumentation() {
    private val run = DeviceCheckRun(this)
    private val app by lazy { targetContext.applicationContext as BrokerApp }

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        waitForIdleSync()
        run.check("accepting the terms and stopping there doesn't start the server") {
            app.prefs.acceptTerms()
            openReceptor()
            SystemClock.sleep(START_WAIT_MS)
            check(!app.connectionHost.isStarted) { "The server started" }
        }
        run.check("the server starts once set-up has let it") {
            app.prefs.setupDone = true
            openReceptor()
            val deadline = SystemClock.uptimeMillis() + START_WAIT_MS
            while (!app.connectionHost.isStarted) {
                check(SystemClock.uptimeMillis() < deadline) { "The server didn't start" }
                SystemClock.sleep(POLL_MS)
            }
        }
        app.connectionHost.stop()
        run.finish()
    }

    private fun openReceptor() {
        val activity = startActivitySync(Intent(targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        waitForIdleSync()
        runOnMainSync(activity::finishAndRemoveTask)
    }

    private companion object {
        const val START_WAIT_MS = 5_000L
        const val POLL_MS = 100L
    }
}
