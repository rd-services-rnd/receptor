package app.receptor.broker.ui.screens.home

import android.content.Context
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.ui.Nav
import app.receptor.broker.ui.Route
import app.receptor.broker.ui.getStringWithArgs
import app.receptor.broker.ui.openBrowser
import app.receptor.broker.ui.screens.setup.isSignInNeeded
import app.receptor.uikit.R as KitR
import app.receptor.uikit.page.BannerAction
import receptor.core.auth.Connection
import receptor.core.connect.ConnectClient
import receptor.core.connect.ConnectFlow
import receptor.core.connect.ConnectStep
import receptor.core.remote.ConnectionRef
import receptor.core.setup.UnfinishedSetup

internal fun buildUnfinishedSetupCard(
    unfinished: UnfinishedSetup,
    isOnComputer: Boolean,
    connect: () -> Unit,
    tryAgain: () -> Unit,
    openBrowser: () -> Unit,
    getText: (Int, List<Any>) -> String,
): NeedsYou? = when (unfinished) {
    is UnfinishedSetup.Connect -> NeedsYou(
        unfinished.client?.let { getText(R.string.home_finish_connecting, listOf(it.agentName)) } ?: getText(R.string.home_finish_connecting_generic, emptyList()),
        actions = listOf(BannerAction(getText(R.string.home_continue, emptyList()), connect)),
        need = Need.SET_UP,
    )
    is UnfinishedSetup.Finish -> NeedsYou(
        getText(R.string.home_finish_connecting, listOf(unfinished.connection.name)),
        getText(R.string.home_finish_on_computer, emptyList()).takeIf { isOnComputer },
        actions = if (isOnComputer) emptyList() else listOf(BannerAction(getText(R.string.connect_finish_open, emptyList()), openBrowser)),
        need = Need.SET_UP,
    )
    is UnfinishedSetup.TryAgain -> NeedsYou(
        getText(R.string.connect_not_collected, listOf(unfinished.connection.name)),
        actions = listOf(BannerAction(getText(KitR.string.common_try_again, emptyList()), tryAgain)),
        need = Need.SET_UP,
    )
    is UnfinishedSetup.Ask -> null
}

internal fun findUnfinishedSetup(app: BrokerApp, connections: List<Connection>, ready: Set<ConnectionRef>?): UnfinishedSetup? =
    UnfinishedSetup.find(app.prefs.firstQuestion, app.prefs.connectingClient, connections, ready, app.clock.now())

internal fun findUnfinishedSetupCard(app: BrokerApp, nav: Nav, context: Context, unfinished: UnfinishedSetup): NeedsYou? {
    val isOnComputer = app.prefs.isConnectingOnComputer
    return buildUnfinishedSetupCard(
        unfinished,
        isOnComputer = isOnComputer,
        connect = { nav.push(findConnectRoute(app)) },
        tryAgain = { if (unfinished is UnfinishedSetup.TryAgain) nav.push(Route.Connect(ConnectFlow.toNextStep(unfinished.client, app.shell.findPublicAddress() != null, isReconnect = true).on(isOnComputer))) },
        openBrowser = { openBrowser(context) },
        getText = context::getStringWithArgs,
    )
}

private fun findConnectRoute(app: BrokerApp): Route {
    val client: ConnectClient? = app.prefs.connectingClient
    val hasAddress = app.shell.findPublicAddress() != null
    val needsSetup = client == null || !app.prefs.hasAcceptedTerms || !hasAddress && isSignInNeeded(app)
    return if (needsSetup) Route.Setup else Route.Connect(ConnectFlow.toNextStep(client, hasAddress, isReconnect = false).on(app.prefs.isConnectingOnComputer))
}

private fun ConnectStep.on(isComputer: Boolean): ConnectStep = if (this is ConnectStep.AddClient) copy(isOnComputer = isComputer) else this
