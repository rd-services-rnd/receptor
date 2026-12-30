package app.receptor.broker.ui.screens.connect

import app.receptor.uikit.page.WorkingRow
import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.control.QuietButton
import app.receptor.uikit.control.QuietEdge
import app.receptor.uikit.control.TonalButton
import app.receptor.uikit.page.CodeBlock
import app.receptor.uikit.page.ShortPage
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Para
import app.receptor.uikit.page.SectionLabel
import app.receptor.uikit.page.StatusLine
import app.receptor.uikit.page.Tone
import app.receptor.uikit.sheet.ConfirmSheet
import app.receptor.uikit.sheet.SheetAction
import app.receptor.uikit.sheet.SheetLead
import app.receptor.uikit.sheet.rememberResumeCount
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.ReceptorTheme
import app.receptor.broker.ui.*

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.receptor.broker.BrokerApp
import app.receptor.androidkit.readDeviceName
import app.receptor.broker.remote.LinkCodeState
import app.receptor.broker.R
import app.receptor.broker.problems.ProblemWords
import app.receptor.broker.problems.StoppedConnection
import receptor.core.connect.AddressAction
import receptor.core.connect.ConnectFlow
import receptor.core.connect.ConnectStep
import receptor.core.connection.HostedKind
import receptor.core.connection.RelayChoice
import receptor.core.gateway.GatewayLinkCode
import receptor.core.gateway.GatewayProgress
import receptor.core.gateway.GatewaySignIn
import receptor.core.wire.RuntimeHeartbeat
import app.receptor.broker.ui.screens.SetupPage
import app.receptor.broker.ui.screens.abilities.ReportedByShellCode

internal fun isGatewayAddressChosen(app: BrokerApp) = app.prefs.parseHostedKind() is HostedKind.Gateway

internal sealed interface LinkCodeOffer {
    data object Hidden : LinkCodeOffer
    data class Disclosure(val isCollapsed: Boolean) : LinkCodeOffer
    data object LinkAgain : LinkCodeOffer
}

internal data class GatewayLayout(
    val linkCode: LinkCodeOffer,
    val isGiveUpOffered: Boolean,
) {
    fun isManageOffered(step: ConnectStep): Boolean = isGiveUpOffered && step == ConnectStep.Choose

    companion object {
        private val UNREADY_HOSTED_STATES = setOf(RuntimeHeartbeat.HOSTED_FAILED, RuntimeHeartbeat.HOSTED_NOT_LINKED)

        fun accountLabel(state: String, account: receptor.core.gateway.GatewayAccount?): String? =
            account?.value?.takeIf { state == RuntimeHeartbeat.HOSTED_ASLEEP }

        fun phoneStateText(progress: GatewayProgress): Int? = when (progress) {
            GatewayProgress.Ready -> R.string.connect_phone_connected
            GatewayProgress.GettingAddress -> R.string.home_link_connecting
            else -> null
        }

        fun addressLabel(gateway: String): Int =
            if (gateway == RelayChoice.RECEPTOR_GATEWAY) R.string.common_receptor_address else R.string.connections_address

        fun isReady(isChosen: Boolean, isGivingUp: Boolean, hasUrl: Boolean, hostedState: String): Boolean =
            isChosen && !isGivingUp && hasUrl && hostedState !in UNREADY_HOSTED_STATES

        fun decide(
            isSettingUp: Boolean,
            progress: GatewayProgress,
            isReady: Boolean,
            isGivingUp: Boolean,
            linkCodeState: LinkCodeState = LinkCodeState.None,
            hasSeparateAccounts: Boolean = true,
        ): GatewayLayout {
            val isChosen = progress != GatewayProgress.Hidden
            val isGiveUpOffered = isChosen && !isGivingUp && (!isSettingUp || progress != GatewayProgress.Ready)
            val linkCode = when {
                progress == GatewayProgress.NotLinked -> LinkCodeOffer.LinkAgain
                isSettingUp || !isReady -> LinkCodeOffer.Hidden
                !hasSeparateAccounts && linkCodeState == LinkCodeState.None -> LinkCodeOffer.Hidden
                else -> LinkCodeOffer.Disclosure(isCollapsed = linkCodeState == LinkCodeState.None)
            }
            return GatewayLayout(linkCode, isGiveUpOffered)
        }
    }
}

@Composable
internal fun Gateway(app: BrokerApp, nav: Nav, tick: Long, step: ConnectStep) {
    val resumed = rememberResumeCount()
    val listenState = rememberListenState(app)
    val status = remember(tick, resumed, listenState) { app.shell.status() }
    val context = LocalContext.current
    val signIn = remember(tick, resumed, listenState) { app.prefs.gatewaySignIn }
    val confirming = remember(tick, resumed, listenState) { (signIn as? GatewaySignIn.Confirming)?.takeIf { it.isCurrentAt(app.clock.now()) } }
    val isPaused = remember(tick, resumed, listenState) { app.access.isPaused() }
    val hostedKind = remember(tick, resumed, listenState) { app.prefs.parseHostedKind() }
    val chosen = hostedKind is HostedKind.Gateway
    val givingUp = remember(tick, resumed, listenState) { app.shell.isHostedGiveUpPending && status.hostedState != RuntimeHeartbeat.HOSTED_FAILED }
    val isReady = GatewayLayout.isReady(chosen, givingUp, hasUrl = status.hostedUrl != null, status.hostedState)
    val progress = remember(hostedKind, status, signIn, givingUp, isPaused, listenState) {
        GatewayProgress.decide(
            hostedKind = hostedKind,
            hostedState = status.hostedState,
            hostedError = status.hostedError,
            signIn = signIn,
            isGivingUp = givingUp,
            isPaused = isPaused,
            isShellStartFailed = status.error != null,
            isShellStopped = listenState.isShellStopped(status.heardAgoMs),
        )
    }
    val linkCodeState = remember(tick, listenState) { app.shell.currentLinkCode() }
    val hasSeparateAccounts = remember(tick, listenState) { app.relayChoice.hasSeparateAccounts(app.prefs.gatewayAccount) }
    val layout = remember(step, progress, isReady, givingUp, linkCodeState, hasSeparateAccounts) {
        GatewayLayout.decide(isSettingUp = step is ConnectStep.SetUpAddress, progress, isReady, givingUp, linkCodeState, hasSeparateAccounts)
    }
    val ownServerHost = app.relayChoice.findOwnServerHost()
    val first = step == ConnectStep.Choose
    val destination = ConnectFlow.readyDestination(step, isReady && confirming == null && app.shell.findPublicAddress() != null)
    val title = if (confirming != null) stringResource(R.string.connect_gateway_confirm, confirming.account.value) else stringResource(when {
        ownServerHost != null -> R.string.relay_title
        first -> R.string.connect_get_address
        else -> R.string.common_receptor_address
    })
    if (destination != null) {
        if (!LocalIsPreviewBeneath.current) LaunchedEffect(destination) {
            if (nav.current == Route.Connect(step)) nav.replace(Route.Connect(destination))
        }
        OpeningNextStep(title, nav)
        return
    }
    val content: @Composable ColumnScope.() -> Unit = {
        if (!first) Gap(Dimens.stackGap)
        WhoRunsTheAddress(ownServerHost, stringResource(if (confirming != null) R.string.connect_requests_pass_through else R.string.connect_gateway_passes_through))
        Gap(Dimens.inset)
        if (chosen) GatewayProgressSection(app, progress, status.hostedUrl, step == ConnectStep.ManageAddress && isReady, status.hostedState)
        if (confirming != null) {
            GatewayConfirm(app, nav, confirming)
        } else if (isReady) {
            val action = ConnectFlow.toAddressAction(step, nav.hasClientStep(), isReady)
            val linkCode = layout.linkCode
            if (action == AddressAction.ConnectAnAgent) {
                FilledButton(stringResource(R.string.common_connect_agent),
                    { nav.push(Route.Connect(ConnectStep.Choose)) }, Modifier.fillMaxWidth())
                if (linkCode is LinkCodeOffer.Disclosure) Gap(Dimens.section)
            }
            if (linkCode is LinkCodeOffer.Disclosure) {
                LinkAccountDisclosure(app, linkCodeState, linkCode.isCollapsed, isPaused)
            }
        } else if (layout.linkCode == LinkCodeOffer.LinkAgain) {
            SectionLabel(stringResource(R.string.connect_gateway_link_again), top = Dimens.stackGap)
            LinkThisPhone(app, linkCodeState, isPaused)
        } else if (GatewaySignIn.isOffered(hostedKind, status.hostedState, status.hostedUrl != null, signIn, givingUp)) {
            app.shell.gatewaySignInNotice?.let { notice ->
                Para(stringResource(notice))
                Gap(Dimens.stackGap)
            }
            FilledButton(stringResource(if (ownServerHost != null) R.string.relay_continue else R.string.connect_gateway_sign_in), {
                app.shell.startGatewaySignIn(step)?.let { openUrl(context, it) }
            }, Modifier.fillMaxWidth(), enabled = !isPaused)
        }
        if (ownServerHost != null && !chosen && confirming == null) ChooseAnotherServer(nav)
        if (!first && layout.isGiveUpOffered) GatewayGiveUp(app, status, isPaused)
        if (first) {
            Gap(Dimens.itemGap)
            if (layout.isManageOffered(step)) QuietButton(stringResource(R.string.connections_manage_address), { nav.pushAddress() }, edge = QuietEdge.START)
            QuietButton(stringResource(R.string.connect_other_ways), { nav.push(Route.Connect(ConnectStep.OtherWays)) }, edge = QuietEdge.START)
        }
    }
    if (confirming != null) ShortPage(title, onUp = { nav.pop() }, actions = {}, facts = content)
    else if (first && nav.isInSetup()) {
        SetupPage(title, onUp = { nav.pop() },
            buttons = { QuietButton(stringResource(R.string.common_not_now), nav::leaveConnect) }, content = content)
    } else if (first) ShortPage(title, onUp = { nav.pop() }, actions = {}, facts = content)
    else Page(title, nav, content = content)
}

@Composable
private fun ColumnScope.LinkAccountDisclosure(
    app: BrokerApp,
    state: LinkCodeState,
    isCollapsed: Boolean,
    isPaused: Boolean,
) {
    var confirming by rememberSaveable { mutableStateOf(false) }
    val title = stringResource(R.string.connect_gateway_link_other_account)
    if (isCollapsed) {
        QuietButton(title, { confirming = true }, enabled = !isPaused, edge = QuietEdge.START)
    } else {
        LinkThisPhone(app, state, isPaused)
    }
    if (confirming) {
        ConfirmSheet(
            title,
            SheetAction(stringResource(R.string.connect_gateway_get_code), SheetAction.Kind.PLAIN) { app.shell.startLinkCodeRequest() },
            { confirming = false },
        ) {
            SheetLead(stringResource(R.string.connect_transfer_warning))
            Para(stringResource(R.string.connect_gateway_link_steps, app.prefs.gatewayUrl.ifBlank { app.relayChoice.gateway } + GatewayLinkCode.LINK_PAGE_PATH))
        }
    }
}

@Composable
private fun ColumnScope.LinkThisPhone(app: BrokerApp, state: LinkCodeState, isPaused: Boolean) {
    val context = LocalContext.current
    Para(stringResource(R.string.connect_gateway_link_steps, app.prefs.gatewayUrl.ifBlank { app.relayChoice.gateway } + GatewayLinkCode.LINK_PAGE_PATH))
    Gap(Dimens.itemGap)
    when (state) {
        LinkCodeState.None -> Unit
        LinkCodeState.Asking -> WorkingRow(stringResource(R.string.connect_gateway_asking))
        is LinkCodeState.Answered -> when (val answer = state.code) {
            is GatewayLinkCode.Issued -> {
                if (answer.isBeforeExpiry(state.atMs, app.clock.now())) {
                    CodeBlock(answer.code)
                    Gap(Dimens.stackGap)
                    Para(stringResource(R.string.connect_gateway_code_expires, clock(context, answer.toExpiresAtMs(state.atMs))), quiet = true)
                } else {
                    Para(stringResource(R.string.connect_gateway_code_expired), quiet = true)
                }
            }
            GatewayLinkCode.GatewayOff -> Para(stringResource(R.string.connect_gateway_off), quiet = true)
            GatewayLinkCode.Refused -> Para(stringResource(R.string.connect_gateway_unknown_phone), quiet = true)
            GatewayLinkCode.Failed -> Para(getAddressWords(app).linkCodeFailed, quiet = true)
        }
    }
    if (state != LinkCodeState.None) Gap(Dimens.itemGap)
    TonalButton(stringResource(R.string.connect_gateway_get_code), { app.shell.startLinkCodeRequest() }, Modifier.fillMaxWidth(), enabled = state != LinkCodeState.Asking && !isPaused)
}

@Composable
private fun ColumnScope.GatewayProgressSection(app: BrokerApp, progress: GatewayProgress, hostedUrl: String?, isReadyToManage: Boolean, state: String) {
    val c = ReceptorTheme.colors
    val context = LocalContext.current
    when (progress) {
        GatewayProgress.Hidden -> return
        GatewayProgress.Ready -> Unit
        is GatewayProgress.Failed -> StatusLine(getAddressWords(app).toFailureLine(progress.error), Tone.Danger, Modifier.padding(start = 4.dp))
        GatewayProgress.GivingUp, GatewayProgress.GettingAddress -> if (!isReadyToManage) {
            WorkingRow(stringResource(if (progress == GatewayProgress.GivingUp) R.string.connect_hosted_giving_up else R.string.connect_getting_address))
        }
        GatewayProgress.Paused -> StatusLine(stringResource(R.string.settings_check_paused), Tone.Ask, Modifier.padding(start = 4.dp))
        GatewayProgress.ShellStartFailed -> {
            StatusLine(readStoppedLine(didStart = false), Tone.Danger, Modifier.padding(start = 4.dp))
            Gap(Dimens.stackGap)
            TonalButton(stringResource(R.string.home_restart), { app.shell.restart() }, Modifier.fillMaxWidth())
        }
        GatewayProgress.ShellStopped -> {
            StatusLine(readStoppedLine(didStart = true), Tone.Danger, Modifier.padding(start = 4.dp))
            Gap(Dimens.stackGap)
            TonalButton(stringResource(R.string.home_restart), { app.shell.restart() }, Modifier.fillMaxWidth())
        }
        GatewayProgress.GivenUp -> StatusLine(stringResource(R.string.connect_gateway_unknown_phone), Tone.Danger, Modifier.padding(start = 4.dp))
        GatewayProgress.NotLinked -> StatusLine(stringResource(R.string.connect_gateway_not_linked), Tone.Danger, Modifier.padding(start = 4.dp))
        GatewayProgress.Off -> Unit
    }
    hostedUrl?.let {
        Gap(Dimens.itemGap)
        if (isReadyToManage) {
            SectionLabel(stringResource(R.string.common_this_phone))
            Para(remember(state) { readDeviceName(context) })
            GatewayLayout.phoneStateText(progress)?.let { text ->
                StatusLine(stringResource(text), Tone.Ok, Modifier.padding(start = 4.dp))
            }
            SectionLabel(stringResource(GatewayLayout.addressLabel(app.relayChoice.gateway)))
        }
        ReportedByShellCode(it)
        GatewayLayout.accountLabel(state, app.prefs.gatewayAccount)?.takeIf { isReadyToManage }?.let { account ->
            SectionLabel(stringResource(R.string.connect_linked_account))
            Para(account)
        }
    }
    if (progress != GatewayProgress.Off) Gap(Dimens.inset)
}

@Composable
private fun readStoppedLine(didStart: Boolean): String {
    val words = ProblemWords.buildStopped(StoppedConnection(didStart), LocalContext.current::getStringWithArgs)
    return stringResource(R.string.home_link_down_reason, words.title)
}
