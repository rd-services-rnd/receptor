package app.receptor.broker.ui.screens.setup

import app.receptor.broker.BrokerApp
import app.receptor.broker.ui.Nav
import app.receptor.broker.ui.Route
import receptor.core.auth.Connection
import receptor.core.connect.ConnectClient
import receptor.core.connect.ConnectStep
import receptor.core.setup.SetupPlace

internal fun isSetupShown(app: BrokerApp): Boolean =
    app.prefs.findSetupPlace().findShown(app.prefs.setupDone, app.auth.connections()) != null

internal fun canLeaveSetup(app: BrokerApp): Boolean =
    app.prefs.findSetupPlace().attempt?.isOpenedFromHome == true || app.auth.connections().isNotEmpty()

internal fun closeSetup(app: BrokerApp, nav: Nav) {
    app.prefs.changeSetupPlace { it.leaving(app.auth.connections()) }
    nav.pop()
}

internal fun continueSetup(app: BrokerApp, nav: Nav) = openSetup(app, nav, SetupPlace::continuing)

internal fun connectAgent(app: BrokerApp, nav: Nav, client: ConnectClient? = null) = openSetup(app, nav) { place ->
    val choosing = place.choosingApp(app.auth.connections(), app.clock.now())
    client?.let { choosing.choosing(it) } ?: choosing
}

internal fun reconnect(app: BrokerApp, nav: Nav, connection: Connection) {
    val step = ConnectStep.findReconnect(connection.path)
    if (step != null) nav.push(Route.Connect(step))
    else openSetup(app, nav) { it.reconnecting(connection, app.auth.connections(), app.clock.now()) }
}

private fun openSetup(app: BrokerApp, nav: Nav, change: (SetupPlace) -> SetupPlace) {
    app.prefs.changeSetupPlace(change)
    app.changed()
    nav.pushOrReturnTo(Route.Setup)
}
