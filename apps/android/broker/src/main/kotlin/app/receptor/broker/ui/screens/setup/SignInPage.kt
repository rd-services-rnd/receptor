package app.receptor.broker.ui.screens.setup

import app.receptor.broker.ui.screens.connect.getAddressWords
import app.receptor.uikit.page.ShortPage
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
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
import receptor.core.setup.PhoneLink
import receptor.core.wire.RuntimeHeartbeat

@Composable
internal fun SignInPage(app: BrokerApp, client: ConnectClient, onUp: (() -> Unit)?, onWithoutAccount: () -> Unit) {
    val context = LocalContext.current
    val words = getAddressWords(app)
    val failure = app.shell.status().takeIf { it.hostedState == RuntimeHeartbeat.HOSTED_FAILED }?.let { words.toFailureLine(it.hostedError) }
    val notice = rememberResumeCount().let { app.shell.gatewaySignInNotice }?.let { stringResource(it) } ?: failure
    val ownServerHost = app.relayChoice.findOwnServerHost()
    ShortPage(stringResource(R.string.setup_sign_in_title, client.agentName), onUp, actions = {
        ConsentAgreement()
        FilledButton(stringResource(if (ownServerHost != null) R.string.relay_continue else R.string.connect_gateway_sign_in), {
            app.prefs.acceptTerms()
            val signInUrl = if (findPhoneLink(app) == PhoneLink.SIGNED_OUT) app.shell.startGatewaySignIn(isInSetup = true) else null
            startServer(app)
            app.changed()
            signInUrl?.let { openUrl(context, it) }
        }, Modifier.fillMaxWidth())
        QuietButton(stringResource(R.string.setup_without_account), onWithoutAccount, edge = QuietEdge.START)
    }) {
        notice?.let {
            Para(it)
            Gap(Dimens.itemGap)
        }
        val sent = stringResource(if (ownServerHost == null) R.string.setup_sign_in_servers else R.string.setup_sign_in_own_server, client.agentName)
        val scope = stringResource(R.string.setup_sign_in_shares, client.agentName) + " " + sent
        if (ownServerHost != null) {
            Para(scope)
            Gap(Dimens.stackGap)
        }
        WhoRunsTheAddress(ownServerHost, passesThrough = scope)
    }
}
