package app.receptor.broker.ui.screens.connect

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.receptor.androidkit.readPhoneSocketHeaders
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.ui.LocalIsPreviewBeneath
import app.receptor.broker.ui.openInBrowser
import app.receptor.broker.ui.screens.agent.toAgentsUrl
import app.receptor.uikit.control.QuietButton
import app.receptor.uikit.control.QuietEdge
import app.receptor.uikit.sheet.rememberResumeCount
import receptor.core.agents.AddPhoneStep
import receptor.core.agents.AdditionProgress
import receptor.core.agents.PhoneAddition
import receptor.core.auth.Connection
import receptor.core.auth.SignInPath
import receptor.core.connect.ConnectClient

@Composable
internal fun OrAddPhone(
    app: BrokerApp, client: ConnectClient, saysAdded: Boolean, tick: Long, onUp: () -> Unit,
    onSaysAdded: (Boolean) -> Unit, onReconnect: () -> Unit,
    resume: @Composable (Connection) -> Unit, addAgent: @Composable (alreadyAdded: () -> Unit) -> Unit,
) {
    val openAgents = rememberOpenAgents(app)
    val appHost = client.appHost ?: return addAgent(onReconnect)
    val phones = app.shell.agentPhones
    var isFresh by rememberSaveable(client) { mutableStateOf(false) }
    val listed = remember(tick) { phones.listed }
    val progress = remember(tick) { phones.progress }
    var checks by rememberSaveable(client) { mutableIntStateOf(0) }
    val checkAgain = {
        phones.forgetResult()
        isFresh = false
        checks += 1
    }
    val isAddingAgent = isFresh && listed?.let { AddPhoneStep.decide(it, appHost) } == AddPhoneStep.AddAgent
    if (!LocalIsPreviewBeneath.current) {
        val resumed = rememberResumeCount()
        LaunchedEffect(resumed, checks) {
            if (!isAddingAgent && progress != AdditionProgress.Working) phones.check()
            isFresh = true
        }
    }
    if (listed == null || !isFresh && progress != AdditionProgress.Working) return CheckingPhones(client.agentName, onUp)
    val step = AddPhoneStep.decide(listed, appHost, saysAdded)
    val actions = AgentPhonesActions(
        agentName = client.agentName,
        progress = progress,
        isAsking = remember(tick) { app.approvals.findSignIn { false } != null },
        onUp = onUp,
        onAdd = { agent, replaces -> phones.add(agent, PhoneAddition(client.agentName, replaces)) },
        onCheckAgain = checkAgain,
        onOpenAgents = {
            phones.forgetResult()
            openAgents()
        },
    )
    when (step) {
        AddPhoneStep.AddAgent ->
            addAgent {
                onSaysAdded(true)
                checkAgain()
            }
        AddPhoneStep.NotOnAccount -> NotOnAccount(actions) { onSaysAdded(false) }
        AddPhoneStep.AddInAgents -> AddInAgents(actions)
        AddPhoneStep.Reconnect -> LaunchedEffect(Unit) { onReconnect() }
        is AddPhoneStep.Resume -> findConnection(app, client)?.let { resume(it) } ?: CheckFailed(actions)
        AddPhoneStep.CheckFailed -> CheckFailed(actions)
        AddPhoneStep.ChooseInAgents -> ChooseInAgents(actions)
        is AddPhoneStep.Waiting -> WaitingForPhone(step.agent, actions)
        is AddPhoneStep.MaybeSamePhone -> MaybeSamePhone(step.agent, step.phone, findOwnName(), actions)
        is AddPhoneStep.AnotherPhone -> AnotherPhone(step.agent, step.phone, findOwnName(), actions)
        is AddPhoneStep.MaybeOneOfPhones -> MaybeOneOfPhones(step.agent, step.phones, actions)
        is AddPhoneStep.SeveralPhones -> SeveralPhones(step.agent, actions)
    }
}

@Composable
internal fun OpenAgentsButton(app: BrokerApp) = QuietButton(stringResource(R.string.agent_phones_open_agents), rememberOpenAgents(app), edge = QuietEdge.START)

@Composable
private fun rememberOpenAgents(app: BrokerApp): () -> Unit {
    val context = LocalContext.current
    return { openInBrowser(context, toAgentsUrl(app.relayChoice.gateway)) }
}

@Composable
private fun findOwnName(): String? {
    val context = LocalContext.current
    return remember { readPhoneSocketHeaders(context).deviceName }
}

private fun findConnection(app: BrokerApp, client: ConnectClient): Connection? = app.auth.connections().lastOrNull {
    it.path == SignInPath.ReceptorAddress && ConnectClient.fromClientName(it.clientName) == client && app.auth.isSignedIn(it.id)
}
