package app.receptor.broker.ui.screens.connect

import app.receptor.uikit.page.DecisionPage
import app.receptor.uikit.control.QuietButton
import app.receptor.uikit.control.QuietEdge
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.Para
import app.receptor.uikit.theme.Dimens
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.ui.*
import receptor.core.connect.ConnectStep

@Composable
internal fun OtherWays(app: BrokerApp, nav: Nav) {
    val ownServerHost = app.relayChoice.findOwnServerHost()
    val needsWebAddress = nav.isInSetup() && app.prefs.findSetupPlace().client?.appHost != null
    DecisionPage(stringResource(R.string.connect_other_ways), onUp = { nav.pop() }, actions = {
        if (!needsWebAddress) QuietButton(stringResource(R.string.connect_terminal_open), { nav.push(Route.Connect(ConnectStep.LocalAddress)) }, edge = QuietEdge.START)
    }) {
        Para(stringResource(R.string.connect_other_ways_lead))
        Gap(Dimens.inset)
        Group {
            if (!needsWebAddress) item {
                ListRow(stringResource(R.string.common_tailscale), subtitle = stringResource(R.string.connect_tailscale_for),
                    onClick = { nav.push(Route.Connect(ConnectStep.Tailscale)) })
            }
            item {
                ListRow(stringResource(R.string.web_title), subtitle = app.prefs.findDirectOrigin()?.host ?: stringResource(R.string.web_for),
                    onClick = { nav.push(Route.Connect(ConnectStep.WebAddress)) })
            }
            item {
                ListRow(stringResource(R.string.relay_title), subtitle = ownServerHost ?: stringResource(R.string.relay_for),
                    onClick = { openOwnServer(nav, ownServerHost) })
            }
        }
    }
}

internal fun openOwnServer(nav: Nav, ownServerHost: String?) {
    if (ownServerHost == null) nav.push(Route.AddRelay()) else nav.pushAddress()
}
