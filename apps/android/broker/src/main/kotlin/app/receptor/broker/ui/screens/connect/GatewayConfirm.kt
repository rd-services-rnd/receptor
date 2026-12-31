package app.receptor.broker.ui.screens.connect

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.uikit.sheet.rememberResumeCount
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.page.Gap
import app.receptor.uikit.control.OutlinedButton
import app.receptor.uikit.page.Para
import app.receptor.broker.ui.rememberFingerprint
import kotlinx.coroutines.delay
import receptor.core.gateway.GatewayAccount
import receptor.core.gateway.GatewaySignIn

@Composable
internal fun AccountToLink(account: GatewayAccount) {
    Para(account.value)
    Gap(Dimens.inset)
}

@Composable
internal fun ColumnScope.GatewayConfirm(app: BrokerApp, confirming: GatewaySignIn.Confirming) {
    val context = LocalContext.current
    val fingerprint = rememberFingerprint()
    val resumed = rememberResumeCount()
    LaunchedEffect(confirming, resumed) {
        delay(confirming.endsAtMs - app.clock.now())
        app.changed()
    }
    Para(stringResource(R.string.connect_gateway_confirm_about), quiet = true)
    Gap(Dimens.stackGap)
    FilledButton(stringResource(R.string.connect_gateway_confirm_link), {
        fingerprint.ask(context.getString(R.string.connect_gateway_confirm_ask), confirming.account.value) { app.shell.confirmGatewaySignIn(confirming) }
    }, Modifier.fillMaxWidth(), enabled = !app.access.isPaused())
    Gap(Dimens.stackGap)
    OutlinedButton(stringResource(R.string.connect_gateway_confirm_decline), { app.shell.declineGatewaySignIn() }, Modifier.fillMaxWidth())
}
