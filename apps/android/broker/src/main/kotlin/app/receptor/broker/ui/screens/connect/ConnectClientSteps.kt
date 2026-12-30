package app.receptor.broker.ui.screens.connect

import app.receptor.uikit.page.isRowStacked
import app.receptor.uikit.page.SectionLabel
import androidx.compose.ui.platform.LocalDensity
import app.receptor.uikit.page.DecisionPage
import app.receptor.uikit.R as KitR
import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.control.QuietButton
import app.receptor.uikit.control.QuietEdge
import app.receptor.uikit.control.QuietLinks
import app.receptor.uikit.control.TonalButton
import app.receptor.uikit.page.CodeBlock
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Para
import app.receptor.uikit.page.StepNumber
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.Glyphs
import app.receptor.uikit.theme.ReceptorTheme
import app.receptor.broker.ui.*

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import receptor.core.agents.AdditionProgress
import receptor.core.auth.Connection
import receptor.core.connect.AppLink
import receptor.core.connect.ClientSteps
import receptor.core.connect.ConnectClient
import receptor.core.connect.ConnectFlow
import receptor.core.connect.ConnectStep
import receptor.core.connect.ReconnectSteps
import receptor.core.connect.SignInPlace
import app.receptor.uikit.page.IconButton
import app.receptor.uikit.page.ShortPage
import app.receptor.broker.ui.screens.abilities.ReportedByShell

@Composable
internal fun AddClient(app: BrokerApp, nav: Nav, signedIn: Connection?, tick: Long, step: ConnectStep.AddClient, tryAgain: (ConnectStep.AddClient) -> Unit) {
    val client = step.client
    val address = remember(tick) { app.shell.findPublicAddress() }
    var isOnComputer by rememberSaveable(client) { mutableStateOf(step.isOnComputer || !client.opensOnPhone) }
    val isAddingPhone = remember(tick) { app.shell.agentPhones.progress == AdditionProgress.Working }
    if (signedIn != null && !isAddingPhone) {
        Connected(app, nav, signedIn, client, tick, SignInPlace.find(client, isOnComputer)) { onComputer ->
            tryAgain(ConnectStep.AddClient(client, isReconnect = onComputer == isOnComputer, isOnComputer = onComputer))
        }
        return
    }
    var isReconnect by rememberSaveable(client, step.isReconnect) { mutableStateOf(step.isReconnect) }
    if (address == null && remember(tick) { app.shell.isAddressOutOfReach() }) return OutOfReach(nav)
    if (address == null) {
        if (!LocalIsPreviewBeneath.current) {
            LaunchedEffect(Unit) { nav.replace(Route.Connect(ConnectFlow.toNextStep(client, hasAddress = false, isReconnect))) }
        }
        OpeningNextStep(stringResource(R.string.connect_add_to, client.displayName), nav)
        return
    }
    if (isReconnect) return AddAgent(app, nav, step, tick, address.url, isReconnect = true, isOnComputer, { isOnComputer = it }) { isReconnect = false }
    OrAddPhone(app, client, tick, onUp = { nav.pop() }, onReconnect = { isReconnect = true }, resume = { Connected(app, nav, it, client, tick) }) { alreadyAdded ->
        AddAgent(app, nav, step, tick, address.url, isReconnect = false, isOnComputer, { isOnComputer = it }, alreadyAdded)
    }
}

@Composable
private fun OutOfReach(nav: Nav) = ShortPage(stringResource(R.string.connect_out_of_reach), onUp = { nav.pop() }, actions = {
    QuietButton(stringResource(R.string.connections_manage_address), { nav.pushAddress() }, edge = QuietEdge.START)
}) {
    Para(stringResource(R.string.connect_out_of_reach_line))
}

@Composable
private fun AddAgent(
    app: BrokerApp, nav: Nav, step: ConnectStep.AddClient, tick: Long, address: String,
    isReconnect: Boolean, isOnComputer: Boolean, onMove: (toComputer: Boolean) -> Unit, onSwap: () -> Unit,
) {
    val client = step.client
    if (!LocalIsPreviewBeneath.current) LaunchedEffect(isOnComputer) { app.prefs.isConnectingOnComputer = SignInPlace.find(client, isOnComputer) == SignInPlace.COMPUTER }
    val hasLeft = rememberHasLeft()
    val listenState = rememberListenState(app)
    val title = when {
        client == ConnectClient.OTHER -> stringResource(R.string.connect_add_address)
        isReconnect && client.appHost != null -> stringResource(R.string.agent_reconnect_title, client.agentName)
        isOnComputer && client.opensOnPhone -> stringResource(R.string.connect_add_on_computer)
        else -> stringResource(R.string.connect_add_to, client.displayName)
    }
    val walkthrough = client.steps as? ClientSteps.Walkthrough
    if (walkthrough != null && !isReconnect && !isOnComputer) {
        return AddOnThisPhone(title, nav, walkthrough, address, client.takeIf { hasLeft }, waiting = { Waiting(app, step, client, tick, listenState, startsNow = false, hasLeft = hasLeft, hasOpenButton = true) }) {
            QuietButton(stringResource(R.string.connect_use_computer), { onMove(true) }, edge = QuietEdge.START)
            QuietButton(stringResource(R.string.connect_already_added), onSwap, edge = QuietEdge.START)
            QuietButton(stringResource(R.string.connect_change_app), { nav.changeClient() }, edge = QuietEdge.START)
            if (!nav.isInSetup()) QuietButton(stringResource(R.string.connections_manage_address), { nav.pushAddress() }, edge = QuietEdge.START)
        }
    }
    val content: @Composable ColumnScope.() -> Unit = {
        val hasOpenButton = !isReconnect && client.appLink != null && !client.opensOnPhone
        Waiting(app, step, client, tick, listenState, startsNow = isOnComputer && (client.opensOnPhone || client.appLink == null), hasLeft = hasLeft, hasOpenButton = hasOpenButton)
        if (isOnComputer) OfferWhileWaiting()
        Gap(Dimens.itemGap)
        if (isReconnect) ReconnectInstructions(client.reconnectSteps, address, step.isOnComputer)
        else ClientInstructions(client.steps, address, isOnComputer, client.takeIf { hasLeft })
        Gap(Dimens.section)
        if (!isReconnect && client.opensOnPhone) {
            QuietButton(stringResource(if (isOnComputer) R.string.connect_use_phone else R.string.connect_use_computer), { onMove(!isOnComputer) }, edge = QuietEdge.START)
        }
        QuietButton(stringResource(if (isReconnect) R.string.connect_first_time else R.string.connect_already_added), onSwap, edge = QuietEdge.START)
        if (isReconnect && client.appHost != null) OpenAgentsButton(app)
        QuietButton(stringResource(R.string.connect_change_app), { nav.changeClient() }, edge = QuietEdge.START)
        if (!nav.isInSetup()) QuietButton(stringResource(R.string.connections_manage_address), { nav.pushAddress() }, edge = QuietEdge.START)
    }
    if (isReconnect) Page(title, nav, content = content) else DecisionPage(title, onUp = { nav.pop() }, actions = {}, facts = content)
}

@Composable
private fun AddOnThisPhone(
    title: String, nav: Nav, steps: ClientSteps.Walkthrough, address: String, opened: ConnectClient?,
    waiting: @Composable () -> Unit, others: @Composable () -> Unit,
) {
    DecisionPage(title, onUp = { nav.pop() }, actions = {
        OpenApp(steps.link, address, opened)
        QuietLinks(others)
    }) {
        waiting()
        Para(steps.finish)
        Gap(Dimens.inset)
        AddressToCopy(address)
    }
}

@Composable
internal fun ColumnScope.ReconnectInstructions(steps: ReconnectSteps, address: String, isOnComputer: Boolean = false) {
    if (!isOnComputer) steps.link?.let {
        OpenApp(it, address)
        Gap(Dimens.section)
    }
    val lines = listOfNotNull(steps.link?.takeIf { isOnComputer }?.let { stringResource(R.string.connect_open_on_computer, it.page.substringAfter("://")) }) + steps.steps
    if (lines.size == 1) {
        Para(lines.single())
    } else {
        lines.forEachIndexed { i, text ->
            if (i > 0) Gap(Dimens.itemGap)
            Numbered(i + 1, text)
        }
    }
    Gap(Dimens.stackGap)
    var showsAddress by rememberSaveable { mutableStateOf(false) }
    val expandState = stringResource(if (showsAddress) KitR.string.common_expanded else KitR.string.common_collapsed)
    val expandLabel = stringResource(KitR.string.common_expand)
    val collapseLabel = stringResource(KitR.string.common_collapse)
    QuietButton(
        stringResource(R.string.connect_need_address),
        onClick = { showsAddress = !showsAddress },
        edge = QuietEdge.START,
        modifier = Modifier.semantics {
            stateDescription = expandState
            if (showsAddress) collapse(collapseLabel) { showsAddress = false; true } else expand(expandLabel) { showsAddress = true; true }
        },
    )
    if (showsAddress) {
        Gap(Dimens.stackGap)
        ConnectCopy(address)
    }
}

@Composable
internal fun ColumnScope.ClientInstructions(steps: ClientSteps, address: String, isOnComputer: Boolean, opened: ConnectClient? = null) {
    when (steps) {
        is ClientSteps.Walkthrough -> {
            if (!isOnComputer || !steps.opensOnPhone) {
                OpenApp(steps.link, address, opened)
                Gap(Dimens.itemGap)
            }
            WalkthroughSteps(steps, address)
        }
        is ClientSteps.Command -> CommandSteps(steps.intro, steps.toCommand(address), steps.signIn)
        is ClientSteps.Address -> {
            Numbered(1, steps.line)
            Gap(Dimens.stackGap)
            ConnectCopy(address, showAddressCheck = false)
        }
    }
}

@Composable
private fun ColumnScope.WalkthroughSteps(steps: ClientSteps.Walkthrough, address: String) {
    steps.beforeAddress.forEachIndexed { i, text ->
        Numbered(i + 1, text)
        Gap(if (i == steps.beforeAddress.lastIndex) Dimens.stackGap else Dimens.itemGap)
    }
    if (steps.beforeAddress.isEmpty()) {
        SectionLabel(stringResource(R.string.common_receptor_address), top = 0.dp)
        AddressToCopy(address)
    } else {
        ConnectCopy(address, showAddressCheck = false)
    }
    (steps.afterAddress + steps.finishOnComputer).forEachIndexed { i, text ->
        Gap(Dimens.itemGap)
        Numbered(steps.beforeAddress.size + i + 1, text)
    }
}

@Composable
private fun ColumnScope.OpenApp(link: AppLink, address: String, opened: ConnectClient? = null) {
    val context = LocalContext.current
    val handOff = rememberHandOff { openInBrowser(context, link.toUrl(address)) }
    SignInHandOffLine(handOff)
    FilledButton(opened?.let { stringResource(R.string.connect_open_again, it.agentName) } ?: link.label, handOff::start, Modifier.fillMaxWidth())
    link.note?.let {
        Gap(Dimens.labelGap)
        Para(it, quiet = true)
    }
}

@Composable
internal fun ColumnScope.CommandSteps(intro: String, command: String, signIn: String) {
    Numbered(1, intro)
    Gap(Dimens.stackGap)
    ConnectCopy(command, isCommand = true)
    Gap(Dimens.itemGap)
    Numbered(2, signIn)
}

@Composable
internal fun ColumnScope.ConnectCopy(value: String, isCommand: Boolean = false, showAddressCheck: Boolean = true) {
    CodeBlock(value)
    if (showAddressCheck) ReportedByShell()
    Gap(Dimens.itemGap)
    CopyButton(value, isCommand)
}

@Composable
private fun ColumnScope.AddressToCopy(address: String) {
    if (isRowStacked(LocalDensity.current.fontScale)) return ConnectCopy(address, showAddressCheck = false)
    val context = LocalContext.current
    val action = stringResource(R.string.connect_copy_address)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Dimens.unit), verticalAlignment = Alignment.CenterVertically) {
        CodeBlock(address, Modifier.weight(1f))
        IconButton(Glyphs.copy, action) { copy(context, action, address) }
    }
}

@Composable
private fun CopyButton(value: String, isCommand: Boolean = false) {
    val context = LocalContext.current
    val action = stringResource(if (isCommand) R.string.activity_copy_command else R.string.connect_copy_address)
    TonalButton(action, { copy(context, action, value) }, Modifier.fillMaxWidth(), icon = Glyphs.copy)
}

@Composable
private fun ColumnScope.Numbered(n: Int, text: String) {
    val c = ReceptorTheme.colors
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        StepNumber(n)
        Text(text, style = ReceptorTheme.type.body, color = c.text)
    }
}
