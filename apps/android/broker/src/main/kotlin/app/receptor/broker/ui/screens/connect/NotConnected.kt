package app.receptor.broker.ui.screens.connect

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.approval.Approvals
import app.receptor.broker.ui.Nav
import app.receptor.broker.ui.Route
import app.receptor.broker.ui.screens.SetupPage
import app.receptor.uikit.R as KitR
import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.control.QuietButton
import app.receptor.uikit.page.Para
import app.receptor.uikit.theme.Dimens
import receptor.core.connect.ConnectStep
import receptor.core.connect.SignInWait

@Composable
internal fun OrNotConnected(app: BrokerApp, nav: Nav, step: ConnectStep, isConnected: Boolean, tick: Long, content: @Composable () -> Unit) {
    var seenId by rememberSaveable(step) { mutableStateOf<String?>(null) }
    val pendingId = remember(tick) { SignInWait.findPending(app.approvals.pending()) { it.kind == Approvals.Kind.SIGN_IN }?.id }
    LaunchedEffect(pendingId) { if (pendingId != null) seenId = pendingId }
    val declined = remember(tick, seenId, pendingId) {
        seenId?.takeIf { pendingId == null && !isConnected }?.let(app.approvals::ended)?.takeIf { it.outcome == Approvals.Ended.Outcome.DECLINED }
    }
    if (declined == null) return content()
    SetupPage(stringResource(R.string.connect_not_connected, declined.who), buttons = {
        FilledButton(stringResource(KitR.string.common_try_again), {
            seenId = null
            if (step is ConnectStep.AddClient) nav.replace(Route.Connect(step.copy(isReconnect = true)))
        }, Modifier.fillMaxWidth())
        QuietButton(stringResource(R.string.connect_go_home), { nav.leaveConnect() })
    }) {
        Para(stringResource(R.string.connect_nothing_shared), top = Dimens.labelGap)
    }
}
