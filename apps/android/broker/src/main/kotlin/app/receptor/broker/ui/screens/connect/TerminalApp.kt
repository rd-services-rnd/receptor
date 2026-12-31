package app.receptor.broker.ui.screens.connect

import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.LocalPageAction
import app.receptor.uikit.page.Page
import app.receptor.uikit.page.Para
import app.receptor.uikit.theme.Dimens
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.ui.*
import receptor.core.auth.Connection
import receptor.core.connect.ConnectClient
import receptor.core.connect.ConnectStep
import receptor.core.connection.ListenPort

@Composable
internal fun TerminalApp(app: BrokerApp, nav: Nav, signedIn: Connection?, tick: Long, onUp: () -> Unit) {
    val listenState = rememberListenState(app)
    if (signedIn != null) {
        Connected(app, nav, signedIn, ConnectClient.OTHER, tick)
        return
    }
    Page(stringResource(R.string.connect_terminal_title), onUp, LocalPageAction.current) {
        Para(stringResource(R.string.connect_terminal_line))
        Para(stringResource(R.string.connect_terminal_not_for_line))
        Gap(Dimens.section)
        val address = app.shell.findLocalAddress()
        if (address == null) {
            TakenPortLine(ListenPort.THIS_PHONE)
            return@Page
        }
        ConnectCopy(address, showAddressCheck = false)
        Gap(Dimens.itemGap)
        Para(stringResource(R.string.connect_sign_in_again), quiet = true)
        Gap(Dimens.section)
        Waiting(app, ConnectStep.LocalAddress, ConnectClient.OTHER, tick, listenState)
    }
}
