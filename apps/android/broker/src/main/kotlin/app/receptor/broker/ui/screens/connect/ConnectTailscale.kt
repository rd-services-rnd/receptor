package app.receptor.broker.ui.screens.connect

import app.receptor.uikit.control.QuietButton
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.LocalPageAction
import app.receptor.uikit.page.Page
import app.receptor.uikit.page.Para
import app.receptor.uikit.sheet.rememberResumeCount
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.ReceptorTheme
import app.receptor.broker.ui.*

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import receptor.core.connect.ClaudeCodeCommand
import receptor.core.auth.Connection
import receptor.core.connect.ConnectClient
import receptor.core.connect.ConnectStep
import app.receptor.broker.ui.screens.agent.TailscaleState
import app.receptor.broker.ui.screens.agent.rememberTailscaleStatus
import receptor.core.connection.ListenPort

@Composable
internal fun TailscaleSteps(app: BrokerApp, nav: Nav, signedIn: Connection?, tick: Long, onUp: () -> Unit) {
    val context = LocalContext.current
    val resumed = rememberResumeCount()
    val listenState = rememberListenState(app, 4000)
    val status = remember(tick, resumed) { app.shell.status() }
    val tailscale = rememberTailscaleStatus(status, resumed)
    val address = remember(tick, resumed) { app.shell.tailnetAddress() }
    if (signedIn != null) {
        Connected(app, nav, signedIn, ConnectClient.OTHER, tick)
        return
    }
    Page(stringResource(R.string.common_tailscale), onUp, LocalPageAction.current) {
        Gap(8.dp)
        TailscaleState(tailscale)
        if (ListenPort.TAILNET in status.takenPorts) TakenPortLine(ListenPort.TAILNET)
        if (address != null) {
            Gap(Dimens.section)
            CommandSteps(stringResource(R.string.connect_tailscale_run), ClaudeCodeCommand.toAddServer(address), ClaudeCodeCommand.SIGN_IN_STEP)
            Gap(Dimens.inset)
            Para(stringResource(R.string.connect_other_client))
            Row(Modifier.fillMaxWidth().padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(address, style = ReceptorTheme.type.mono, color = ReceptorTheme.colors.text, modifier = Modifier.weight(1f))
                val addressLabel = stringResource(R.string.connections_address)
                QuietButton(stringResource(R.string.connections_copy), { copy(context, addressLabel, address) })
            }
            Gap(Dimens.itemGap)
            Para(stringResource(R.string.connect_sign_in_again), quiet = true)
            Gap(Dimens.section)
            Waiting(app, ConnectStep.Tailscale, ConnectClient.OTHER, tick, listenState)
        }
    }
}
