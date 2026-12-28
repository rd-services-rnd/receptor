package app.receptor.broker.connection

import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.BrokerService

class ConnectionControl(
    private val app: BrokerApp,
    private val host: BrokerConnectionHost,
) {
    fun start() {
        if (app.access.isPaused()) return
        BrokerLog.runOrLetRecorderHandleFailure("Broker service start failed") { BrokerService.start(app) }
        host.start()
    }

    fun stop() = host.stop()

    fun reload() = host.reload()

    fun report(): Boolean {
        if (app.access.isPaused()) return false
        if (!host.isStarted && app.prefs.setupDone) start()
        return host.report()
    }

    fun createLinkCode(): Boolean {
        if (app.access.isPaused()) return false
        return host.createLinkCode()
    }

    fun giveUpHosted(request: String): Boolean {
        if (app.access.isPaused()) return false
        return host.giveUpHosted(request)
    }
}
