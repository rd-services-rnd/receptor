package app.receptor.broker.ui.screens.home

import android.content.Context
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.connection.ShellControl
import app.receptor.broker.ui.Nav
import app.receptor.broker.ui.getStringWithArgs
import app.receptor.broker.ui.screens.setup.continueSetup
import app.receptor.broker.ui.screens.setup.reconnect
import app.receptor.uikit.R as KitR
import app.receptor.uikit.page.BannerAction
import receptor.core.auth.Connection
import receptor.core.setup.UnfinishedSetup

internal fun buildUnfinishedSetupCard(
    unfinished: UnfinishedSetup,
    connect: () -> Unit,
    tryAgain: () -> Unit,
    getText: (Int, List<Any>) -> String,
): NeedsYou? = when (unfinished) {
    is UnfinishedSetup.Connect -> NeedsYou(
        unfinished.client?.let { getText(R.string.home_finish_connecting, listOf(it.agentName)) } ?: getText(R.string.home_setup_finish, emptyList()),
        actions = listOf(BannerAction(getText(R.string.home_continue, emptyList()), connect)),
        need = Need.SET_UP,
    )
    is UnfinishedSetup.TryAgain -> NeedsYou(
        getText(R.string.connect_not_collected, listOf(unfinished.connection.name)),
        actions = listOf(BannerAction(getText(KitR.string.common_try_again, emptyList()), tryAgain)),
        need = Need.SET_UP,
    )
    is UnfinishedSetup.Ask -> null
}

internal fun listUnfinishedSetup(app: BrokerApp, connections: List<Connection>, status: ShellControl.Status): List<UnfinishedSetup> =
    UnfinishedSetup.list(app.prefs.findSetupPlace(), app.prefs.setupDone, connections, status.readyConnections, status.isLinkOnline, app.clock.now())

internal fun findUnfinishedSetupCard(app: BrokerApp, nav: Nav, context: Context, unfinished: UnfinishedSetup): NeedsYou? = buildUnfinishedSetupCard(
    unfinished,
    connect = { continueSetup(app, nav) },
    tryAgain = { if (unfinished is UnfinishedSetup.TryAgain) reconnect(app, nav, unfinished.connection) },
    getText = context::getStringWithArgs,
)
