package app.receptor.broker.ui.screens.connect

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.approval.Approvals
import app.receptor.broker.approval.openRequest
import app.receptor.broker.ui.getStringWithArgs
import app.receptor.uikit.R as KitR
import app.receptor.uikit.page.Banner
import app.receptor.uikit.page.BannerAction

@Composable
internal fun WaitingForAnswer(request: Approvals.Request) {
    val context = LocalContext.current
    Banner(
        title = request.toWaitingTitle(context::getStringWithArgs),
        text = request.act,
        actions = listOf(
            BannerAction(stringResource(R.string.common_review)) { openRequest(context, request.id) },
            BannerAction(stringResource(KitR.string.common_cancel)) { BrokerApp.of(context).approvals.answer(request.id, Approvals.Reply(false)) },
        ),
    )
}
