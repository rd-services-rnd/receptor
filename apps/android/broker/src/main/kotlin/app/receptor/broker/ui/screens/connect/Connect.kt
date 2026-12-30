package app.receptor.broker.ui.screens.connect

import receptor.core.auth.SignInPath
import app.receptor.uikit.control.TonalButton
import app.receptor.uikit.page.Banner
import app.receptor.uikit.page.BannerAction
import app.receptor.uikit.page.CodeBlock
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.Para
import app.receptor.uikit.page.SectionLabel
import app.receptor.uikit.page.StatusLine
import app.receptor.uikit.page.Tone
import app.receptor.uikit.sheet.rememberResumeCount
import app.receptor.uikit.theme.Dimens
import app.receptor.broker.approval.openRequest
import app.receptor.broker.ui.*

import android.app.KeyguardManager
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.receptor.broker.approval.Approvals
import app.receptor.broker.BrokerApp
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.R
import kotlinx.coroutines.delay
import receptor.core.auth.Connection
import receptor.core.connect.ConnectClient
import receptor.core.connect.ConnectFlow
import receptor.core.connect.ConnectSignIns
import receptor.core.connect.ConnectStep
import receptor.core.connect.SignInWait
import receptor.core.connect.WaitState
import receptor.core.gateway.GatewayProgress

internal fun toTryItLine(template: String, connection: Connection, chosen: ConnectClient): String =
    template.format(chosen.toAskedName(connection.clientName))

internal fun toWaitingLine(template: String, generic: String, client: ConnectClient): String =
    if (client == ConnectClient.OTHER) generic else template.format(client.agentName)

internal fun findWaitingHint(client: ConnectClient, asksToKeepOpen: Boolean, hasLeft: Boolean): Int? = when {
    client.appLink != null && hasLeft -> R.string.connect_still_waiting
    client.appLink != null && !client.opensOnPhone -> R.string.connect_open_in_browser
    asksToKeepOpen -> R.string.connect_keep_open
    else -> null
}

internal class ReconnectFacts(val hasAddress: Boolean)

internal fun getReconnectFacts(app: BrokerApp) = ReconnectFacts(hasAddress = app.shell.findPublicAddress() != null)

internal fun toReconnectRoute(connection: Connection, facts: ReconnectFacts): Route =
    if (facts.hasAddress && connection.path == SignInPath.ReceptorAddress) Route.ReconnectInApp(connection.id)
    else Route.Connect(ConnectFlow.toReconnectStep(connection.clientName, connection.path, facts.hasAddress))

internal fun pushReconnect(app: BrokerApp, nav: Nav, connection: Connection) {
    handleReconnect(connection, nav, getReconnectFacts(app))
}

internal fun handleReconnect(connection: Connection, nav: Nav, facts: ReconnectFacts) {
    nav.push(toReconnectRoute(connection, facts))
}

internal data class ShellListenState(val waitedMs: Long = 0L, val isReportStartFailed: Boolean = false) {
    fun isShellStopped(heardAgoMs: Long?): Boolean =
        GatewayProgress.isShellStopped(heardAgoMs, waitedMs, isReportStartFailed)
}

@Composable
internal fun rememberListenState(app: BrokerApp, ms: Long = 2000): ShellListenState {
    if (LocalIsPreviewBeneath.current) return ShellListenState()
    val owner = LocalLifecycleOwner.current
    var state by remember { mutableStateOf(ShellListenState()) }
    LaunchedEffect(owner, app, ms) {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val startedAtMs = app.clock.now()
            while (true) {
                val ok = app.shell.report()
                state = ShellListenState(
                    waitedMs = (app.clock.now() - startedAtMs).coerceAtLeast(0L),
                    isReportStartFailed = !ok && !app.access.isPaused(),
                )
                delay(ms)
            }
        }
    }
    return state
}

@Composable
internal fun rememberSignedInConnection(app: BrokerApp, step: ConnectStep, tick: Long): Connection? {
    val webAddress = remember(tick) { app.prefs.findDirectOrigin()?.base }
    val grantStamps = rememberSaveable(step, webAddress) { HashMap(ConnectSignIns.buildGrantStamps(app.auth.connections())) }
    return remember(tick, grantStamps) {
        ConnectSignIns.findSignedInSince(grantStamps, app.auth.connections(), step) {
            app.auth.isSignedIn(it.id) && OwnerPermissions.findAgent(app, it.id) != null
        }
    }
}

private const val KEYGUARD_POLL_MS = 250L

@Composable
internal fun Waiting(
    app: BrokerApp,
    step: ConnectStep,
    client: ConnectClient,
    tick: Long,
    listenState: ShellListenState,
    asksToKeepOpen: Boolean = client != ConnectClient.OTHER,
    startsNow: Boolean = !client.opensOnPhone,
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val resumed = rememberResumeCount()
    val openedAtMs = rememberSaveable { app.clock.now() }
    val isPreviewBeneath = LocalIsPreviewBeneath.current
    val pendingSignIn = remember(tick, resumed) {
        SignInWait.findPending(app.approvals.pending()) { it.kind == Approvals.Kind.SIGN_IN }
    }
    var hasLeft by rememberSaveable { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { if (context.activity()?.isChangingConfigurations != true) hasLeft = true }
    var openedIds by rememberSaveable { mutableStateOf(listOf<String>()) }
    val pendingId = pendingSignIn?.id
    if (!isPreviewBeneath && pendingId != null) {
        LaunchedEffect(pendingId, owner) {
            owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                if (pendingId in openedIds) return@repeatOnLifecycle
                val keyguard = context.getSystemService(KeyguardManager::class.java) ?: return@repeatOnLifecycle
                while (keyguard.isKeyguardLocked) {
                    delay(KEYGUARD_POLL_MS)
                }
                if (SignInWait.shouldAutoOpen(pendingId, isPreviewBeneath = false, isResumed = true, isKeyguardLocked = false, openedIds = openedIds.toSet())) {
                    openedIds = openedIds + pendingId
                    openRequest(context, pendingId)
                }
            }
        }
    }
    if (pendingSignIn != null) {
        Banner(
            title = stringResource(R.string.home_request_waiting, pendingSignIn.who),
            text = pendingSignIn.act,
            actions = listOf(
                BannerAction(stringResource(R.string.common_review)) {
                    if (pendingSignIn.id !in openedIds) openedIds = openedIds + pendingSignIn.id
                    openRequest(context, pendingSignIn.id)
                },
            ),
        )
        return
    }
    val unfinished = remember(tick, listenState) { app.auth.findUnfinishedSignIn(openedAtMs, step::isAwaitingSignInFrom) }
    val status = app.shell.status()
    val state = WaitState.decide(
        isPaused = app.access.isPaused(),
        isRunning = status.running,
        isStartFailed = status.error != null,
        isSilent = listenState.isShellStopped(status.heardAgoMs),
        waitedMs = listenState.waitedMs,
    )
    when (state) {
        WaitState.STARTING -> Unit
        WaitState.PAUSED -> StatusLine(stringResource(R.string.connect_waiting_paused), Tone.Ask, Modifier.padding(start = Dimens.unit))
        WaitState.STOPPED -> {
            StatusLine(stringResource(R.string.connect_waiting_stopped), Tone.Danger, Modifier.padding(start = Dimens.unit))
            Gap(Dimens.stackGap)
            TonalButton(stringResource(R.string.home_restart), { app.shell.restart() }, Modifier.fillMaxWidth())
        }
        WaitState.LISTENING -> {
            if (unfinished != null) {
                StatusLine(stringResource(R.string.connect_unfinished, unfinished.name), Tone.Ask, Modifier.padding(start = Dimens.unit))
                Gap(Dimens.itemGap)
            }
            if (startsNow || hasLeft) WaitingLines(client, asksToKeepOpen, hasLeft)
        }
    }
}

@Composable
private fun WaitingLines(client: ConnectClient, asksToKeepOpen: Boolean, hasLeft: Boolean) {
    Para(toWaitingLine(stringResource(R.string.connect_waiting), stringResource(R.string.connect_waiting_generic), client))
    findWaitingHint(client, asksToKeepOpen, hasLeft)?.let { Para(stringResource(it, client.agentName), quiet = true) }
}

@Composable
fun ConnectScreen(app: BrokerApp, nav: Nav, step: ConnectStep, tick: Long) {
    val signedIn = rememberSignedInConnection(app, step, tick)
    HoldPairingWindow(app, step, isConnected = signedIn != null)
    OrNotConnected(app, nav, step, isConnected = signedIn != null, tick) { ConnectPage(app, nav, step, signedIn, tick) }
}

@Composable
private fun ConnectPage(app: BrokerApp, nav: Nav, step: ConnectStep, signedIn: Connection?, tick: Long) {
    when (step) {
        ConnectStep.Choose -> Gateway(app, nav, tick, step)
        ConnectStep.OtherWays -> OtherWays(app, nav)
        ConnectStep.LocalAddress -> QuestionAccess(app, nav, step, tick) { TerminalApp(app, nav, signedIn, tick) }
        ConnectStep.GatewayClient -> ChooseClient(app, nav)
        ConnectStep.WebAddress -> QuestionAccess(app, nav, step, tick) { WebAddress(app, nav, signedIn, tick) }
        is ConnectStep.SetUpAddress, ConnectStep.ManageAddress -> Gateway(app, nav, tick, step)
        is ConnectStep.AddClient -> QuestionAccess(app, nav, step, tick) { AddClient(app, nav, signedIn, tick, step) }
        ConnectStep.Tailscale -> QuestionAccess(app, nav, step, tick) { TailscaleSteps(app, nav, signedIn, tick) }
    }
}

@Composable
private fun ChooseClient(app: BrokerApp, nav: Nav) {
    Page(stringResource(R.string.connect_which_app), nav) {
        app.shell.findPublicAddress()?.let {
            SectionLabel(getAddressWords(app).name)
            CodeBlock(it.url)
            Gap(Dimens.stackGap)
        }
        Group {
            ConnectClient.entries.forEach { client ->
                item {
                    ListRow(
                        client.displayName,
                        subtitle = client.planNote,
                        onClick = { nav.push(Route.Connect(ConnectFlow.toNextStep(client, hasAddress = app.shell.findPublicAddress() != null, isReconnect = false))) },
                    )
                }
            }
        }
    }
}
