package app.receptor.broker.ui.screens.agent

import app.receptor.uikit.control.QuietButton
import app.receptor.uikit.control.QuietEdge
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.StatusLine
import app.receptor.uikit.page.Tone
import app.receptor.uikit.theme.Dimens
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.connection.ShellControl
import app.receptor.broker.ui.*
import app.receptor.broker.ui.screens.connect.TakenPortLine
import app.receptor.broker.ui.screens.connect.getAddressWords
import receptor.core.auth.Connection
import receptor.core.auth.SignInPath
import receptor.core.connect.ConnectStep
import receptor.core.connect.TailscaleStatus
import receptor.core.connection.ListenPort

internal enum class WayToReach { ADDRESS, WEB_ADDRESS, TAILSCALE, TERMINAL }

internal fun listWaysToReach(
    hasWebAddress: Boolean,
    tailscale: TailscaleStatus,
    hasTailnetAddress: Boolean,
    connections: List<Connection>,
): List<WayToReach> = buildList {
    add(WayToReach.ADDRESS)
    if (hasWebAddress) add(WayToReach.WEB_ADDRESS)
    if (tailscale != TailscaleStatus.MISSING || hasTailnetAddress) add(WayToReach.TAILSCALE)
    if (connections.any { it.path == SignInPath.ThisPhone }) add(WayToReach.TERMINAL)
}

@Composable
internal fun WaysToReach(app: BrokerApp, nav: Nav, status: ShellControl.Status, tailscale: TailscaleStatus, public: String?, connections: List<Connection>) {
    val webHost = app.prefs.findDirectOrigin()?.host
    val tailnetHost = status.tailnetName ?: status.tailnetIp
    val ways = listWaysToReach(webHost != null, tailscale, tailnetHost != null, connections)
    Group {
        ways.forEach { way ->
            item {
                when (way) {
                    WayToReach.ADDRESS -> AddressRow(app, nav, public)
                    WayToReach.WEB_ADDRESS -> ListRow(stringResource(R.string.web_title), subtitle = findTakenPortText(status, ListenPort.WEB_ADDRESS) ?: webHost,
                        onClick = { nav.push(Route.Connect(ConnectStep.WebAddress)) })
                    WayToReach.TAILSCALE -> ListRow(stringResource(R.string.common_tailscale), onClick = { nav.push(Route.Reach(ReachPath.TAILNET)) }, below = {
                        if (ListenPort.TAILNET in status.takenPorts) TakenPortLine(ListenPort.TAILNET)
                        else tailnetHost?.let { Address(it) }
                        if (tailscale == TailscaleStatus.OFF) StatusLine(stringResource(R.string.common_off), Tone.Ok)
                    })
                    WayToReach.TERMINAL -> ListRow(stringResource(R.string.connect_terminal_title), subtitle = findTakenPortText(status, ListenPort.THIS_PHONE),
                        onClick = { nav.push(Route.Connect(ConnectStep.LocalAddress)) })
                }
            }
        }
    }
    Gap(Dimens.itemGap)
    QuietButton(stringResource(R.string.connect_other_ways), { nav.push(Route.Connect(ConnectStep.OtherWays)) }, edge = QuietEdge.START)
}

@Composable
private fun findTakenPortText(status: ShellControl.Status, port: ListenPort): String? =
    if (port in status.takenPorts) stringResource(R.string.port_taken, port.number) else null

@Composable
private fun AddressRow(app: BrokerApp, nav: Nav, public: String?) {
    val name = getAddressWords(app).name
    if (public == null) {
        ListRow(name, subtitle = stringResource(R.string.connections_not_set_up), onClick = { nav.pushAddress() })
    } else {
        ListRow(name, onClick = { nav.push(Route.Reach(ReachPath.PUBLIC)) }, below = { Address(hostOf(public)) })
    }
}
