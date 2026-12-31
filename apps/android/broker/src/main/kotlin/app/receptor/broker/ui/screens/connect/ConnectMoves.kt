package app.receptor.broker.ui.screens.connect

import app.receptor.broker.BrokerApp
import app.receptor.broker.ui.Nav
import app.receptor.broker.ui.Route
import receptor.core.connect.ConnectFlow
import receptor.core.connect.ConnectStep
import receptor.core.connect.SignInPlace

internal class ConnectMoves(
    val onUp: () -> Unit,
    val onChange: (ConnectStep.AddClient) -> Unit,
    val onChangeApp: () -> Unit,
    val onAddressLost: (ConnectStep.AddClient) -> Unit = {},
    val onManageAddress: (() -> Unit)? = null,
)

internal class AddingMoves(
    val connect: ConnectMoves,
    val isAddedInApp: Boolean,
    val onAddedInApp: (Boolean) -> Unit,
    val tryAgain: (ConnectStep.AddClient) -> Unit,
)

internal fun buildRouteMoves(app: BrokerApp, nav: Nav) = ConnectMoves(
    onUp = { nav.pop() },
    onChange = { step ->
        val isComputer = SignInPlace.find(step.client, step.isOnComputer) == SignInPlace.COMPUTER
        app.prefs.changeSetupPlace { it.moving(step.client, toComputer = isComputer) }
        nav.replace(Route.Connect(step))
    },
    onChangeApp = nav::changeClient,
    onAddressLost = { step -> nav.replace(Route.Connect(ConnectFlow.toNextStep(step.client, hasAddress = false, step.isReconnect))) },
    onManageAddress = nav::pushAddress,
)
