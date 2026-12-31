package app.receptor.broker.ui.screens.connect

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.ui.Nav
import app.receptor.broker.ui.Route
import app.receptor.uikit.R as KitR
import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.control.QuietButton
import app.receptor.uikit.control.QuietEdge
import app.receptor.uikit.page.Para
import app.receptor.uikit.page.ShortPage
import receptor.core.connect.ConnectClient
import receptor.core.connect.ConnectStep
import receptor.core.connect.SetupEnding

@Composable
internal fun OrNotConnected(app: BrokerApp, nav: Nav, step: ConnectStep, isConnected: Boolean, tick: Long, tryAgain: (ConnectStep.AddClient) -> Unit, content: @Composable () -> Unit) {
    var sinceMs by rememberSaveable(step) { mutableLongStateOf(app.clock.now()) }
    val ended = remember(tick, sinceMs) { app.approvals.findLastEndedSignIn(sinceMs).takeIf { app.approvals.findSignIn() == null } }
    val ending = ended?.outcome?.toSetupEnding()
    if (ending == null || isConnected) return content()
    val startAgain = {
        sinceMs = app.clock.now()
        if (step is ConnectStep.AddClient) tryAgain(step.toTryAgain(ended.who))
    }
    NotConnected(ending, ended.who, findStartElsewhere(app, step), startAgain, nav::leaveConnect)
}

private fun findStartElsewhere(app: BrokerApp, step: ConnectStep): ConnectClient? {
    val client = (step as? ConnectStep.AddClient)?.client ?: return null
    return client.takeIf { !it.opensOnPhone || app.prefs.findSetupPlace().isOnComputer }
}

@Composable
internal fun NotConnected(ending: SetupEnding, who: String, startsIn: ConnectClient?, onTryAgain: () -> Unit, onHome: () -> Unit) {
    val again = stringResource(KitR.string.common_try_again) to onTryAgain
    val home = stringResource(R.string.connect_go_home) to onHome
    val (main, other) = if (ending == SetupEnding.REFUSED) home to again else again to home
    ShortPage(toEndingTitle(ending, who), onUp = null, actions = {
        FilledButton(main.first, main.second, Modifier.fillMaxWidth())
        QuietButton(other.first, other.second, edge = QuietEdge.START)
    }) {
        Para(startsIn?.let { stringResource(R.string.connect_start_again_in, it.agentName) } ?: stringResource(R.string.connect_start_again_below))
    }
}

@Composable
internal fun toEndingTitle(ending: SetupEnding, who: String): String = when (ending) {
    SetupEnding.RAN_OUT -> stringResource(R.string.approval_ran_out_heading, who)
    SetupEnding.REFUSED -> stringResource(R.string.connect_not_connected, who)
    SetupEnding.WRONG_NUMBER -> stringResource(R.string.connect_mismatch)
    SetupEnding.NOT_FINISHED -> stringResource(R.string.connect_not_collected, who)
}
