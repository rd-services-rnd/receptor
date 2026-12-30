package app.receptor.broker.ui.screens.home

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.ui.LocalIsPreviewBeneath
import app.receptor.broker.ui.Nav
import app.receptor.broker.ui.Route
import app.receptor.broker.ui.screens.connect.askInApp
import app.receptor.broker.ui.screens.connect.toAskLabel
import app.receptor.broker.ui.screens.setup.isSignInNeeded
import app.receptor.uikit.R as KitR
import app.receptor.uikit.page.BannerAction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import receptor.core.agents.PhoneToAsk
import receptor.core.auth.Connection
import receptor.core.connect.ConnectClient
import receptor.core.connect.ConnectFlow
import receptor.core.connect.ConnectStep
import receptor.core.remote.ConnectionRef
import receptor.core.setup.UnfinishedSetup

private const val PHONE_CHECK_MS = 3_000L

internal fun buildUnfinishedSetupCard(
    unfinished: UnfinishedSetup,
    hasQuestion: Boolean,
    connect: () -> Unit,
    tryAgain: () -> Unit,
    ask: () -> Unit,
    dismiss: () -> Unit,
    getText: (Int, List<Any>) -> String,
): NeedsYou = when (unfinished) {
    is UnfinishedSetup.Connect -> NeedsYou(
        unfinished.client?.let { getText(R.string.home_finish_connecting, listOf(it.agentName)) } ?: getText(R.string.home_finish_connecting_generic, emptyList()),
        getText(R.string.home_question_saved, emptyList()).takeIf { hasQuestion },
        actions = listOf(BannerAction(getText(R.string.home_continue, emptyList()), connect)),
        need = Need.SET_UP,
    )
    is UnfinishedSetup.Finish -> NeedsYou(
        getText(R.string.home_finish_in_app, listOf(unfinished.connection.name)),
        getText(R.string.home_question_saved, emptyList()),
        actions = emptyList(),
        need = Need.SET_UP,
    )
    is UnfinishedSetup.TryAgain -> NeedsYou(
        getText(R.string.connect_not_collected, listOf(unfinished.connection.name)),
        getText(R.string.home_question_saved, emptyList()),
        actions = listOf(BannerAction(getText(KitR.string.common_try_again, emptyList()), tryAgain)),
        need = Need.SET_UP,
    )
    is UnfinishedSetup.Ask -> NeedsYou(
        getText(R.string.home_question_ready, listOf(unfinished.question.topic)),
        actions = listOf(
            BannerAction(toAskLabel(unfinished.client) { getText(it, emptyList()) }, ask),
            BannerAction(getText(R.string.common_dismiss, emptyList()), dismiss),
        ),
        need = Need.SET_UP,
    )
}

internal fun findUnfinishedSetupCard(app: BrokerApp, nav: Nav, context: Context, connections: List<Connection>, ready: Set<ConnectionRef>?, getText: (Int, List<Any>) -> String): NeedsYou? {
    val question = app.prefs.firstQuestion
    val unfinished = UnfinishedSetup.find(question, app.prefs.connectingClient, connections, ready, app.clock.now()) ?: return null
    return buildUnfinishedSetupCard(
        unfinished,
        hasQuestion = question != null,
        connect = { nav.push(findConnectRoute(app)) },
        tryAgain = { if (unfinished is UnfinishedSetup.TryAgain) nav.push(Route.Connect(ConnectFlow.toNextStep(unfinished.client, app.shell.findPublicAddress() != null, isReconnect = true))) },
        ask = { if (unfinished is UnfinishedSetup.Ask) askOnThisPhone(app, nav, context, unfinished) },
        dismiss = {
            app.prefs.forgetFirstQuestion()
            app.changed()
        },
        getText = getText,
    )
}

private fun askOnThisPhone(app: BrokerApp, nav: Nav, context: Context, unfinished: UnfinishedSetup.Ask) {
    val phones = app.shell.agentPhones
    app.scope.launch {
        if (unfinished.client.appHost != null) withTimeoutOrNull(PHONE_CHECK_MS) { phones.check() }
        val phone = phones.findPhoneToAsk(unfinished.client)
        withContext(Dispatchers.Main) {
            if (phone == PhoneToAsk.NotIdentified) nav.push(Route.Connect(ConnectStep.AddClient(unfinished.client)))
            else askInApp(context, unfinished.client, unfinished.question.toPrompt(phone))
        }
    }
}

private fun findConnectRoute(app: BrokerApp): Route {
    val client: ConnectClient? = app.prefs.connectingClient
    val hasAddress = app.shell.findPublicAddress() != null
    val needsSetup = client == null || !app.prefs.hasAcceptedTerms || !hasAddress && isSignInNeeded(app)
    return if (needsSetup) Route.Setup else Route.Connect(ConnectFlow.toNextStep(client, hasAddress, isReconnect = false))
}

@Composable
internal fun ForgetAnsweredQuestion(app: BrokerApp, connections: List<Connection>) {
    if (LocalIsPreviewBeneath.current) return
    val isAnswered = UnfinishedSetup.isAnswered(connections)
    LaunchedEffect(isAnswered) { if (isAnswered) app.prefs.forgetFirstQuestion() }
}
