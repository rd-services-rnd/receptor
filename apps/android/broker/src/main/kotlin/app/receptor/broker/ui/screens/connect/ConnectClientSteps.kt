package app.receptor.broker.ui.screens.connect

import app.receptor.uikit.page.DecisionPage
import app.receptor.uikit.R as KitR
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.Role
import app.receptor.uikit.control.Chip
import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.control.QuietButton
import app.receptor.uikit.control.QuietEdge
import app.receptor.uikit.control.TonalButton
import app.receptor.uikit.page.CodeBlock
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Para
import app.receptor.uikit.page.SectionLabel
import app.receptor.uikit.page.StepNumber
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.Glyphs
import app.receptor.uikit.theme.ReceptorTheme
import app.receptor.broker.ui.*

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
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
import receptor.core.auth.Connection
import receptor.core.connect.AppLink
import receptor.core.connect.ClientSteps
import receptor.core.connect.ConnectClient
import receptor.core.connect.ConnectFlow
import receptor.core.connect.ConnectStep
import receptor.core.connect.ReconnectSteps
import app.receptor.broker.ui.screens.abilities.ReportedByShell

@Composable
internal fun AddClient(app: BrokerApp, nav: Nav, signedIn: Connection?, tick: Long, step: ConnectStep.AddClient, tryAgain: (ConnectStep.AddClient) -> Unit) {
    val client = step.client
    val address = remember(tick) { app.shell.findPublicAddress() }
    val listenState = rememberListenState(app)
    var isOnComputer by rememberSaveable(client) { mutableStateOf(step.isOnComputer || !client.opensOnPhone) }
    if (signedIn != null) {
        Connected(app, nav, signedIn, client, tick, isOnThisPhone = !isOnComputer) { onComputer ->
            tryAgain(ConnectStep.AddClient(client, isReconnect = true, isOnComputer = onComputer))
        }
        return
    }
    var isReconnect by rememberSaveable(client, step.isReconnect) { mutableStateOf(step.isReconnect) }
    if (address == null) {
        if (!LocalIsPreviewBeneath.current) {
            LaunchedEffect(Unit) { nav.replace(Route.Connect(ConnectFlow.toNextStep(client, hasAddress = false, isReconnect))) }
        }
        OpeningNextStep(stringResource(R.string.connect_add_to, client.displayName), nav)
        return
    }
    val title = if (client == ConnectClient.OTHER) stringResource(R.string.connect_add_address)
        else stringResource(R.string.connect_add_to, client.displayName)
    val walkthrough = client.steps as? ClientSteps.Walkthrough
    if (walkthrough != null && !isReconnect && !isOnComputer) {
        return AddOnThisPhone(title, nav, walkthrough, address.url, waiting = { Waiting(app, step, client, tick, listenState, startsNow = false) }) {
            QuietButton(stringResource(R.string.connect_use_computer), { isOnComputer = true }, edge = QuietEdge.START)
            QuietButton(stringResource(R.string.connect_already_added), { isReconnect = true }, edge = QuietEdge.START)
            QuietButton(stringResource(R.string.connect_change_app), { nav.changeClient() }, edge = QuietEdge.START)
            if (!nav.isInSetup()) QuietButton(stringResource(R.string.connections_manage_address), { nav.pushAddress() }, edge = QuietEdge.START)
        }
    }
    Page(title, nav) {
        Waiting(app, step, client, tick, listenState, startsNow = isOnComputer)
        Gap(Dimens.itemGap)
        if (isReconnect) ReconnectInstructions(client.reconnectSteps, address.url, step.isOnComputer)
        else ClientInstructions(client.steps, address.url, isOnComputer)
        Gap(Dimens.section)
        if (!isReconnect && client.opensOnPhone) {
            QuietButton(stringResource(if (isOnComputer) R.string.connect_use_phone else R.string.connect_use_computer), { isOnComputer = !isOnComputer }, edge = QuietEdge.START)
        }
        QuietButton(stringResource(if (isReconnect) R.string.connect_first_time else R.string.connect_already_added), { isReconnect = !isReconnect }, edge = QuietEdge.START)
        QuietButton(stringResource(R.string.connect_change_app), { nav.changeClient() }, edge = QuietEdge.START)
        if (!nav.isInSetup()) QuietButton(stringResource(R.string.connections_manage_address), { nav.pushAddress() }, edge = QuietEdge.START)
    }
}

@Composable
private fun AddOnThisPhone(
    title: String, nav: Nav, steps: ClientSteps.Walkthrough, address: String,
    waiting: @Composable () -> Unit, others: @Composable () -> Unit,
) {
    DecisionPage(title, { nav.pop() }, actions = {
        OpenApp(steps.link, address)
        CopyButton(address)
        others()
    }) {
        waiting()
        Para(steps.finish)
        Gap(Dimens.inset)
        CodeBlock(address)
        ReportedByShell()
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
internal fun ColumnScope.ClientInstructions(steps: ClientSteps, address: String, isOnComputer: Boolean) {
    when (steps) {
        is ClientSteps.Walkthrough -> {
            if (!isOnComputer || !steps.opensOnPhone) {
                OpenApp(steps.link, address)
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
    ConnectCopy(address)
    (steps.afterAddress + steps.finish).forEachIndexed { i, text ->
        Gap(Dimens.itemGap)
        Numbered(steps.beforeAddress.size + i + 1, text)
    }
}

@Composable
private fun ColumnScope.OpenApp(link: AppLink, address: String) {
    val context = LocalContext.current
    FilledButton(link.label, { openUrl(context, link.toUrl(address)) }, Modifier.fillMaxWidth())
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
private fun CopyButton(value: String, isCommand: Boolean = false) {
    val context = LocalContext.current
    val action = stringResource(if (isCommand) R.string.activity_copy_command else R.string.connect_copy_address)
    TonalButton(action, { copy(context, action, value) }, Modifier.fillMaxWidth(), icon = Glyphs.copy)
}

@Composable
private fun ColumnScope.Numbered(n: Int, text: String) {
    val c = ReceptorTheme.colors
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        StepNumber(n)
        Text(text, style = ReceptorTheme.type.body, color = c.text)
    }
}
