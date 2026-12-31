package app.receptor.broker.ui.screens.setup

import app.receptor.broker.BrokerApp

internal fun startServer(app: BrokerApp) {
    if (app.prefs.setupDone) return
    app.prefs.setupDone = true
    app.onOwnerOpened()
    app.shell.start()
    app.changed()
}
