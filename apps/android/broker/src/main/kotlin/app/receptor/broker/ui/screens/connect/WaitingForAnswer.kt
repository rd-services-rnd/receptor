package app.receptor.broker.ui.screens.connect

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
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
import app.receptor.uikit.page.LocalPageNotice
import app.receptor.uikit.sheet.rememberResumeCount

@Composable
internal fun ShowWaitingSignIn(app: BrokerApp, tick: Long, isAskedBy: (clientName: String) -> Boolean, content: @Composable () -> Unit) {
    val resumed = rememberResumeCount()
    val own = remember(tick, resumed, isAskedBy) { app.approvals.findSignIn(isAskedBy) }
    val shown = own ?: remember(tick, resumed) { app.approvals.findSignIn() }
    CompositionLocalProvider(LocalPageNotice provides shown?.let { { WaitingForAnswer(it, canCancel = it === own) } }, content = content)
}

@Composable
internal fun WaitingForAnswer(request: Approvals.Request, canCancel: Boolean) {
    val context = LocalContext.current
    val review = BannerAction(stringResource(R.string.common_review)) { openRequest(context, request.id) }
    val cancel = BannerAction(stringResource(KitR.string.common_cancel)) { BrokerApp.of(context).approvals.answer(request.id, Approvals.Reply(false)) }
    Banner(title = request.toWaitingTitle(context::getStringWithArgs), text = request.waitingLine, actions = listOfNotNull(review, cancel.takeIf { canCancel }))
}
