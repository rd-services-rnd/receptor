package app.receptor.broker.connection

import app.receptor.broker.BrokerApp

private const val REPORT_WAIT_MS = 5_000L
private const val RESTART_WAIT_MS = 15_000L

internal suspend fun BrokerApp.askShellForReport(): Boolean =
    shellHeartbeats.findReportAfter(ask = { shell.report() }, REPORT_WAIT_MS) { true } != null

internal suspend fun BrokerApp.restartShellAndWait(): Boolean {
    val stopped = runtimeHeartbeat?.instance
    return shellHeartbeats.findReportAfter(ask = shell::restart, RESTART_WAIT_MS) {
        it.instance != stopped && (it.isRunning || it.error != null)
    } != null
}
