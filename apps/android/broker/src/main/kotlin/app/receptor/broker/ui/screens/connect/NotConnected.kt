package app.receptor.broker.ui.screens.connect

import app.receptor.uikit.page.ResultPage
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
import app.receptor.uikit.R as KitR
import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.control.QuietButton
import app.receptor.uikit.control.QuietEdge
import app.receptor.uikit.page.Para
import receptor.core.connect.ConnectStep
import receptor.core.connect.SignInWait

@Composable
internal fun OrNotConnected(app: BrokerApp, nav: Nav, step: ConnectStep, isConnected: Boolean, tick: Long, content: @Composable () -> Unit) {
    var seenId by rememberSaveable(step) { mutableStateOf<String?>(null) }
    val pendingId = remember(tick) { SignInWait.findPending(app.approvals.pending()) { it.kind == Approvals.Kind.SIGN_IN && it.addition == null }?.id }
    LaunchedEffect(pendingId) { if (pendingId != null) seenId = pendingId }
    val declined = remember(tick, seenId, pendingId) {
        seenId?.takeIf { pendingId == null && !isConnected }?.let(app.approvals::ended)?.takeIf { it.outcome in NOT_CONNECTED }
    }
    if (declined == null) return content()
    val isWrongNumber = declined.outcome == Approvals.Ended.Outcome.WRONG_NUMBER
    val tryAgain = {
        seenId = null
        if (step is ConnectStep.AddClient) nav.replace(Route.Connect(step.copy(isReconnect = true)))
    }
    val again = stringResource(KitR.string.common_try_again) to tryAgain
    val home = stringResource(R.string.connect_go_home) to nav::leaveConnect
    val (main, other) = if (isWrongNumber) again to home else home to again
    ResultPage(if (isWrongNumber) stringResource(R.string.connect_mismatch) else stringResource(R.string.connect_not_connected, declined.who), onUp = null, actions = {
        FilledButton(main.first, main.second, Modifier.fillMaxWidth())
        QuietButton(other.first, other.second, edge = QuietEdge.START)
    }) {
        Para(stringResource(R.string.connect_nothing_shared))
    }
}

private val NOT_CONNECTED = setOf(Approvals.Ended.Outcome.DECLINED, Approvals.Ended.Outcome.WRONG_NUMBER)
