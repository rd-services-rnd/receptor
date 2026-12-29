package app.receptor.broker.ui.screens.setup

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.ui.Nav
import app.receptor.broker.ui.openUrl
import app.receptor.broker.ui.screens.ConsentAgreement
import app.receptor.broker.ui.screens.ConsentStatement
import app.receptor.broker.ui.screens.ConsentStatements
import app.receptor.broker.ui.screens.SetupPage
import app.receptor.broker.ui.screens.connect.WhoRunsTheAddress
import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.control.QuietButton
import app.receptor.uikit.page.Gap
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.Glyphs
import receptor.core.connect.ConnectClient
import receptor.core.connect.ConnectFlow
import receptor.core.connect.ConnectStep
import receptor.core.gateway.GatewaySignIn

@Composable
internal fun SignInPage(app: BrokerApp, nav: Nav, client: ConnectClient, onUp: (() -> Unit)?) {
    val context = LocalContext.current
    val ownServerHost = app.relayChoice.findOwnServerHost()
    SetupPage(stringResource(R.string.setup_sign_in_title, client.agentName), onUp, buttons = {
        ConsentAgreement()
        FilledButton(stringResource(if (ownServerHost != null) R.string.relay_continue else R.string.connect_gateway_sign_in), {
            app.prefs.acceptTerms()
            val step = ConnectFlow.toNextStep(client, hasAddress = app.shell.findPublicAddress() != null, isReconnect = false)
            leaveSetup(app, nav, step)
            if (step is ConnectStep.SetUpAddress && isSignInOffered(app)) app.shell.startGatewaySignIn(step)?.let { openUrl(context, it) }
        }, Modifier.fillMaxWidth())
        QuietButton(stringResource(R.string.setup_without_account), { leaveSetup(app, nav, ConnectStep.OtherWays) })
    }) {
        Gap(Dimens.labelGap)
        ConsentStatements()
        Gap(Dimens.itemGap)
        ConsentStatement(Glyphs.lock, stringResource(R.string.setup_nothing_shared))
        Gap(Dimens.section)
        WhoRunsTheAddress(ownServerHost, R.string.setup_passes_through)
    }
}

private fun isSignInOffered(app: BrokerApp): Boolean {
    val status = app.shell.status()
    return GatewaySignIn.isOffered(app.prefs.parseHostedKind(), status.hostedState, status.hostedUrl != null, app.prefs.gatewaySignIn, app.shell.isHostedGiveUpPending)
}
