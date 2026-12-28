package app.receptor.broker.ui.screens.connect

import receptor.core.auth.SignInPath
import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.control.TonalButton
import app.receptor.uikit.page.Banner
import app.receptor.uikit.page.BannerAction
import app.receptor.uikit.page.CodeBlock
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.Para
import app.receptor.uikit.page.QuoteBlock
import app.receptor.uikit.page.SectionLabel
import app.receptor.uikit.page.StatusLine
import app.receptor.uikit.page.Tone
import app.receptor.uikit.sheet.rememberResumeCount
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.ReceptorTheme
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
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.approval.Approvals
import app.receptor.broker.BrokerApp
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.R
import kotlinx.coroutines.delay
import receptor.core.abilities.AbilityId
import receptor.core.auth.Connection
import receptor.core.policy.ModeText
import receptor.core.connect.ConnectClient
import receptor.core.connect.ConnectFlow
import receptor.core.connect.ConnectSignIns
import receptor.core.connect.ConnectStep
import receptor.core.connect.SignInWait
import receptor.core.connect.WaitState
import receptor.core.gateway.GatewayProgress
import app.receptor.broker.ui.screens.SetupPage
import app.receptor.broker.ui.screens.agent.AgentSandboxStatus
import app.receptor.broker.ui.screens.toSharedAbilityNames

internal fun toTryItLine(template: String, connection: Connection, chosen: ConnectClient): String =
    template.format(chosen.toAskedName(connection.clientName))

internal fun toWaitingLine(template: String, generic: String, client: ConnectClient): String =
    if (client == ConnectClient.OTHER) generic else template.format(client.agentName)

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
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val resumed = rememberResumeCount()
    val openedAtMs = rememberSaveable { app.clock.now() }
    val isPreviewBeneath = LocalIsPreviewBeneath.current
    val pendingSignIn = remember(tick, resumed) {
        SignInWait.findPending(app.approvals.pending()) { it.kind == Approvals.Kind.SIGN_IN }
    }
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
            WaitingLines(client, asksToKeepOpen)
        }
    }
}

@Composable
private fun WaitingLines(client: ConnectClient, asksToKeepOpen: Boolean) {
    Para(toWaitingLine(stringResource(R.string.connect_waiting), stringResource(R.string.connect_waiting_generic), client))
    if (asksToKeepOpen) Para(stringResource(R.string.connect_keep_open), quiet = true)
}

internal fun finishConnect(nav: Nav, newConnectionId: String, hasConnection: (String) -> Boolean) {
    nav.leaveConnect()
    val showing = nav.current as? Route.Connection
    if (showing != null && !hasConnection(showing.connectionId)) {
        nav.replace(Route.Connection(newConnectionId))
    }
}

@Composable
internal fun Connected(app: BrokerApp, nav: Nav, conn: Connection, client: ConnectClient, tick: Long) {
    val c = ReceptorTheme.colors
    val record = remember(conn.id, tick) { OwnerPermissions.findAgent(app, conn.id) }
    val shared = remember(conn.id, tick) { Abilities.listChosenForAgent(app, conn.id) }
    val canReadNotifications = remember(conn.id, tick) {
        Abilities.listUsable(Abilities.getGrantFacts(app), shared).any { it.id == AbilityId.NOTIFICATIONS }
    }
    SetupPage(
        stringResource(R.string.connect_is_connected, conn.name),
        buttons = {
            FilledButton(
                stringResource(R.string.connect_done),
                { finishConnect(nav, conn.id) { id -> app.auth.connections().any { it.id == id } } },
                Modifier.fillMaxWidth(),
            )
        },
    ) {
        Gap(Dimens.inset)
        Group {
            record?.let { item { ListRow(stringResource(R.string.connections_mode), value = ModeText.toTitle(it.view)) } }
            item {
                val subtitle = toSharedAbilityNames(app.features, shared)
                val count = stringResource(R.string.setup_abilities_on, shared.size)
                ListRow(stringResource(R.string.common_abilities), subtitle = subtitle.ifEmpty { null }, value = count)
            }
        }
        record?.let { AgentSandboxStatus(app, conn.id, conn.name, it, tick) }
        SectionLabel(toTryItLine(stringResource(R.string.connect_try_it), conn, client))
        QuoteBlock(stringResource(if (canReadNotifications) R.string.setup_connected_example else R.string.connect_sample_prompt))
    }
}

@Composable
fun ConnectScreen(app: BrokerApp, nav: Nav, step: ConnectStep, tick: Long) {
    val signedIn = rememberSignedInConnection(app, step, tick)
    HoldPairingWindow(app, step, isConnected = signedIn != null)
    when (step) {
        ConnectStep.Choose -> Gateway(app, nav, tick, step)
        ConnectStep.OtherWays -> OtherWays(app, nav)
        ConnectStep.LocalAddress -> TerminalApp(app, nav, signedIn, tick)
        ConnectStep.GatewayClient -> ChooseClient(app, nav)
        ConnectStep.WebAddress -> WebAddress(app, nav, signedIn, tick)
        is ConnectStep.SetUpAddress, ConnectStep.ManageAddress -> Gateway(app, nav, tick, step)
        is ConnectStep.AddClient -> AddClient(app, nav, signedIn, tick, step)
        ConnectStep.Tailscale -> TailscaleSteps(app, nav, signedIn, tick)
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
                        onClick = { nav.push(Route.Connect(ConnectFlow.toNextStep(client, hasAddress = app.shell.findPublicAddress() != null, isReconnect = false))) },
                    )
                }
            }
        }
    }
}
