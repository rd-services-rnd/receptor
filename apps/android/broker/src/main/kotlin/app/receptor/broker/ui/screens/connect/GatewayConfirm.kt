package app.receptor.broker.ui.screens.connect

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.ui.Nav
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.page.Gap
import app.receptor.uikit.control.OutlinedButton
import app.receptor.uikit.page.Para
import app.receptor.broker.ui.rememberFingerprint
import receptor.core.gateway.GatewaySignIn

@Composable
internal fun ColumnScope.GatewayConfirm(app: BrokerApp, nav: Nav, confirming: GatewaySignIn.Confirming) {
    val context = LocalContext.current
    val fingerprint = rememberFingerprint()
    Para(stringResource(R.string.connect_gateway_confirm, confirming.account.value))
    Gap(Dimens.stackGap)
    Para(stringResource(R.string.connect_gateway_confirm_about), quiet = true)
    Gap(Dimens.stackGap)
    FilledButton(stringResource(R.string.connect_gateway_confirm_link), {
        fingerprint.ask(context.getString(R.string.connect_gateway_confirm_ask), confirming.account.value) { app.shell.confirmGatewaySignIn(confirming) }
    }, Modifier.fillMaxWidth(), enabled = !app.access.isPaused())
    Gap(Dimens.stackGap)
    OutlinedButton(stringResource(R.string.connect_gateway_confirm_decline), {
        app.shell.declineGatewaySignIn()
        nav.returnToSetupSignIn()
    }, Modifier.fillMaxWidth())
}
