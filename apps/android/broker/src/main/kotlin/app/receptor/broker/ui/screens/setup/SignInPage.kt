package app.receptor.broker.ui.screens.setup

import app.receptor.uikit.page.DecisionPage
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.ui.Nav
import app.receptor.broker.ui.openUrl
import app.receptor.broker.ui.screens.ConsentAgreement
import app.receptor.broker.ui.screens.connect.WhoRunsTheAddress
import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.control.QuietButton
import app.receptor.uikit.control.QuietEdge
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Para
import app.receptor.uikit.sheet.rememberResumeCount
import app.receptor.uikit.theme.Dimens
import receptor.core.connect.ConnectClient
import receptor.core.connect.ConnectFlow
import receptor.core.connect.ConnectStep
import receptor.core.gateway.GatewaySignIn

@Composable
internal fun SignInPage(app: BrokerApp, nav: Nav, client: ConnectClient, onUp: (() -> Unit)?) {
    val context = LocalContext.current
    val resumed = rememberResumeCount()
    val wasCancelled = remember(resumed) { app.prefs.gatewaySignIn is GatewaySignIn.Started }
    val notice = app.shell.gatewaySignInNotice ?: R.string.setup_still_signed_out.takeIf { wasCancelled }
    val ownServerHost = app.relayChoice.findOwnServerHost()
    DecisionPage(stringResource(R.string.setup_sign_in_title, client.agentName), onUp, actions = {
        ConsentAgreement()
        FilledButton(stringResource(if (ownServerHost != null) R.string.relay_continue else R.string.connect_gateway_sign_in), {
            app.prefs.acceptTerms()
            val step = ConnectFlow.toNextStep(client, hasAddress = app.shell.findPublicAddress() != null, isReconnect = false)
            val signInUrl = if (step is ConnectStep.SetUpAddress && isSignInNeeded(app)) app.shell.startGatewaySignIn(step) else null
            if (signInUrl == null) leaveSetup(app, nav, step)
            else {
                finishSetup(app)
                openUrl(context, signInUrl)
            }
        }, Modifier.fillMaxWidth())
        QuietButton(stringResource(R.string.setup_without_account), { leaveSetup(app, nav, ConnectStep.OtherWays) }, edge = QuietEdge.START)
    }) {
        notice?.let {
            Para(stringResource(it))
            Gap(Dimens.itemGap)
        }
        val sent = stringResource(if (ownServerHost == null) R.string.setup_sign_in_servers else R.string.setup_sign_in_own_server, client.agentName)
        val scope = if (notice == null) stringResource(R.string.setup_sign_in_shares, client.agentName) + " " + sent else sent
        if (ownServerHost != null) {
            Para(scope)
            Gap(Dimens.stackGap)
        }
        WhoRunsTheAddress(ownServerHost, passesThrough = scope)
    }
}

internal fun isSignInNeeded(app: BrokerApp): Boolean {
    val status = app.shell.status()
    val signIn = app.prefs.gatewaySignIn
    if (signIn is GatewaySignIn.Confirming && signIn.isCurrentAt(app.clock.now())) return false
    return GatewaySignIn.isOffered(app.prefs.parseHostedKind(), status.hostedState, status.hostedUrl != null, signIn, app.shell.isHostedGiveUpPending)
}
