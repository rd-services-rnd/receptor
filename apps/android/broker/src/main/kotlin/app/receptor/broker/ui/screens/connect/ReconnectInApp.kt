package app.receptor.broker.ui.screens.connect

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.ui.LocalIsPreviewBeneath
import app.receptor.broker.ui.Nav
import app.receptor.broker.ui.Page
import app.receptor.broker.ui.Route
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.WorkingRow
import app.receptor.uikit.theme.Dimens
import receptor.core.connect.ConnectClient

@Composable
internal fun ReconnectInAppScreen(app: BrokerApp, nav: Nav, connectionId: String, tick: Long) {
    val connection = remember(tick, connectionId) { app.auth.connection(connectionId) }
    val address = remember(tick) { app.shell.findPublicAddress() }
    val isSignedIn = remember(tick, connectionId) { app.auth.isSignedIn(connectionId) }
    if (connection == null || address == null || isSignedIn) {
        if (!LocalIsPreviewBeneath.current) {
            LaunchedEffect(Unit) { if (nav.current == Route.ReconnectInApp(connectionId)) nav.pop() }
        }
        return
    }
    Page(stringResource(R.string.agent_reconnect_title, connection.name), nav) {
        Gap(Dimens.itemGap)
        ReconnectInstructions(ConnectClient.fromClientName(connection.clientName).reconnectSteps, address.url)
    }
}

@Composable
internal fun OpeningNextStep(title: String, nav: Nav) {
    Page(title, nav) { WorkingRow(stringResource(R.string.connect_opening_next), Modifier.padding(top = Dimens.itemGap)) }
}
