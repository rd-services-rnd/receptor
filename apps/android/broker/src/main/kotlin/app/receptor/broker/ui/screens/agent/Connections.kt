package app.receptor.broker.ui.screens.agent

import app.receptor.broker.agents.listSignedOutAgentIds
import app.receptor.uikit.page.GroupScope
import app.receptor.uikit.control.ButtonPair
import app.receptor.uikit.control.DestructiveButton
import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.control.QuietButton
import app.receptor.uikit.control.QuietEdge
import app.receptor.uikit.control.TonalButton
import app.receptor.uikit.page.CodeBlock
import app.receptor.uikit.page.EmptyState
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.Para
import app.receptor.uikit.page.SectionLabel
import app.receptor.uikit.page.StatusLine
import app.receptor.uikit.page.Tone
import app.receptor.uikit.page.Trailing
import app.receptor.uikit.sheet.rememberResumeCount
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.Glyphs
import app.receptor.uikit.theme.ReceptorTheme
import app.receptor.broker.apps.openIntentOrAppInfo
import app.receptor.broker.ui.*

import app.receptor.broker.ui.screens.connect.TakenPortLine
import receptor.core.connection.ListenPort
import receptor.core.wire.TrafficPath
import app.receptor.broker.BrokerLog
import receptor.core.events.CronShape
import receptor.core.events.EventKind
import app.receptor.broker.events.toScheduleText
import android.content.Intent
import android.content.res.Resources
import androidx.annotation.StringRes
import android.provider.Settings
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import app.receptor.broker.R
import app.receptor.broker.events.Triggers
import receptor.core.auth.Connection
import receptor.core.connect.ConnectStep
import receptor.core.connect.TailscaleStatus
import app.receptor.broker.agents.OwnerPermissions
import receptor.core.policy.ModeText
import java.time.LocalTime
import app.receptor.broker.ui.screens.abilities.ReportedByShell
import app.receptor.broker.ui.screens.connect.WhoRunsTheAddress
import app.receptor.broker.ui.screens.connect.getAddressWords
import app.receptor.broker.ui.screens.connect.pushReconnect
import app.receptor.broker.ui.screens.home.connectAgent
import app.receptor.broker.ui.screens.home.connectionLine

private const val FRESH_MS = 3L * 86_400_000

internal fun hostOf(address: String) = address.removePrefix("https://").removePrefix("http://").removeSuffix("/mcp")

@Composable
internal fun TrafficLine(at: Long, modifier: Modifier = Modifier) {
    val text = when {
        at == 0L -> stringResource(R.string.connections_nothing_through_yet)
        System.currentTimeMillis() - at < FRESH_MS -> stringResource(R.string.connections_last_used_through, ago(at, LocalContext.current::getStringWithArgs))
        else -> stringResource(R.string.connections_not_used_since, date(at))
    }
    StatusLine(text, Tone.Ok, modifier)
}

@Composable
internal fun Address(text: String) {
    Text(text, style = ReceptorTheme.type.mono, color = ReceptorTheme.colors.text2)
}

internal fun listModeTitles(app: BrokerApp): Map<String, String> =
    OwnerPermissions.listAgents(app).associate { it.connection.id to ModeText.toTitle(it.record.view) }

internal fun listPausedAgentIds(app: BrokerApp, connections: List<Connection>): Set<String> =
    connections.map { it.id }.filter(app.agentPauses::isPaused).toSet()

internal fun GroupScope.connectionRows(
    app: BrokerApp,
    nav: Nav,
    conns: List<Connection>,
    modes: Map<String, String>,
    pausedIds: Set<String>,
    signedOutIds: Set<String>,
    connectingLines: Map<String, Int>,
    resume: (Connection) -> Unit,
    singleLineSubtitle: Boolean = false,
    activeSubtitle: @Composable (Connection, String?) -> String,
) {
    conns.forEach { conn ->
        item {
            val agentPaused = conn.id in pausedIds
            val mode = modes[conn.id]
            val subtitle = when {
                conn.id in signedOutIds -> EndedAccess.toEndedAccess(conn).let { if (mode == null) stringResource(it.row) else stringResource(it.rowWithMode, mode) }
                agentPaused -> if (mode == null) stringResource(R.string.common_paused) else stringResource(R.string.connections_paused_mode, mode)
                else -> connectingLines[conn.id]?.let { stringResource(it) } ?: activeSubtitle(conn, mode)
            }
            ListRow(
                conn.name,
                subtitle = subtitle,
                singleLineSubtitle = singleLineSubtitle,
                trailing = when {
                    conn.id in signedOutIds && conn.path == receptor.core.auth.SignInPath.ReceptorAddress ->
                        Trailing.Pill(stringResource(R.string.agent_reconnect)) { pushReconnect(app, nav, conn) }
                    agentPaused -> Trailing.Pill(stringResource(R.string.connections_resume)) { resume(conn) }
                    else -> null
                },
                onClick = { nav.push(Route.Connection(conn.id)) },
            )
        }
    }
}

@Composable
fun ConnectionsScreen(app: BrokerApp, nav: Nav, tick: Long) {
    val context = LocalContext.current
    val resumed = rememberResumeCount()
    val resume = rememberAgentResume(app)
    val paused = remember(tick) { app.access.isPaused() }
    val conns = remember(tick) { app.auth.connections() }
    val modes = remember(tick) { listModeTitles(app) }
    val pausedIds = remember(tick, conns) { listPausedAgentIds(app, conns) }
    val signedOutIds = remember(tick, conns) { listSignedOutAgentIds(app, conns) }
    val triggers = remember(tick) { app.triggers.all().groupingBy { it.connectionId }.eachCount() }
    val status = remember(tick, resumed) { app.shell.status() }
    val tailscale = rememberTailscaleStatus(status, resumed)
    val public = remember(tick) { app.shell.publicAddress() }
    var isDisconnectAllOpen by rememberSaveable { mutableStateOf(false) }

    Page(stringResource(R.string.common_connections), nav) {
        SectionLabel(stringResource(R.string.connections_who_can_use))
        if (conns.isEmpty()) {
            EmptyState(stringResource(R.string.common_nothing_connected))
        } else {
            Group {
                connectionRows(app, nav, conns, modes, pausedIds, signedOutIds, listConnectingLines(conns, status.readyConnections, app.clock.now()), resume) { connection, mode ->
                    connectionLine(context.resources, connection, mode, paused, triggers[connection.id] ?: 0)
                }
            }
        }
        Gap(12.dp)
        FilledButton(stringResource(R.string.common_connect_agent), { connectAgent(app, nav) }, Modifier.fillMaxWidth())

        SectionLabel(stringResource(R.string.connections_how_they_reach))
        WaysToReach(app, nav, status, tailscale, public, conns)
        if (conns.isNotEmpty()) {
            Gap(Dimens.section)
            DestructiveButton(stringResource(R.string.common_disconnect_everything), { isDisconnectAllOpen = true }, Modifier.fillMaxWidth())
        }
    }
    if (isDisconnectAllOpen) {
        DisconnectAllSheet(app, conns) { isDisconnectAllOpen = false }
    }
}

@Composable
fun ReachScreen(app: BrokerApp, nav: Nav, path: ReachPath, tick: Long) {
    val resumed = rememberResumeCount()
    val status = remember(tick, resumed) { app.shell.status() }
    if (path == ReachPath.TAILNET) {
        val address = remember(tick, resumed) { app.shell.tailnetAddress() }
        val tailscale = rememberTailscaleStatus(status, resumed)
        Page(stringResource(R.string.common_tailscale), nav) {
            Gap(8.dp)
            TailscaleState(tailscale)
            if (ListenPort.TAILNET in status.takenPorts) TakenPortLine(ListenPort.TAILNET)
            if (address != null) {
                SectionLabel(stringResource(R.string.connections_address))
                CopyCard(address)
                Gap(12.dp)
                TrafficLine(app.prefs.traffic(TrafficPath.TAILNET), Modifier.padding(start = 4.dp))
            }
            Gap(Dimens.section)
            FilledButton(stringResource(R.string.common_connect_agent), { nav.push(Route.Connect(ConnectStep.Tailscale)) }, Modifier.fillMaxWidth())
        }
    } else {
        val address = remember(tick) { app.shell.findPublicAddress() }
        val words = getAddressWords(app)
        Page(words.name, nav) {
            if (address == null) {
                Gap(8.dp)
                if (words.ownServerHost != null) {
                    EmptyState(stringResource(R.string.connections_not_set_up), action = stringResource(R.string.connections_manage_address), onAction = { nav.pushAddress() })
                    return@Page
                }
                EmptyState(stringResource(R.string.connections_no_receptor_address), action = stringResource(R.string.connections_set_up_address), onAction = { nav.pushAddress() })
                return@Page
            }
            Gap(8.dp)
            WhoRunsTheAddress(words.ownServerHost)
            SectionLabel(stringResource(R.string.connections_address))
            CopyCard(address.url)
            Gap(Dimens.section)
            Box(Modifier.fillMaxWidth()) {
                QuietButton(stringResource(R.string.connections_manage_address), { nav.pushAddress() }, edge = QuietEdge.START)
            }
        }
    }
}

@Composable
internal fun ColumnScope.CopyCard(text: String, label: String = stringResource(R.string.connections_address)) {
    val context = LocalContext.current
    CodeBlock(text)
    ReportedByShell()
    Gap(8.dp)
    ButtonPair(
        first = { TonalButton(stringResource(R.string.connections_copy), { copy(context, label, text) }, icon = Glyphs.copy) },
        second = { TonalButton(stringResource(R.string.connections_share), { share(context, text) }, icon = Glyphs.share) },
    )
}

@Composable
internal fun rememberTailscaleStatus(status: app.receptor.broker.connection.ShellControl.Status, resumed: Int): TailscaleStatus {
    val context = LocalContext.current
    val isInstalled = remember(resumed) { isInstalled(context, TAILSCALE) }
    return TailscaleStatus.decide(isInstalled, status.tailnetIp)
}

@Composable
internal fun TailscaleState(tailscale: TailscaleStatus) {
    val context = LocalContext.current
    when (tailscale) {
        TailscaleStatus.MISSING -> {
            Para(stringResource(R.string.connections_tailscale_missing))
            Gap(12.dp)
            TonalButton(stringResource(R.string.connections_get_tailscale), {
                openIntentOrAppInfo(
                    context,
                    Intent(Intent.ACTION_VIEW, android.net.Uri.parse("market://details?id=$TAILSCALE")),
                    Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://play.google.com/store/apps/details?id=$TAILSCALE")),
                )
            })
        }
        TailscaleStatus.OFF -> {
            Para(stringResource(R.string.connections_tailscale_off_open))
            Gap(12.dp)
            TonalButton(stringResource(R.string.connections_open_tailscale), {
                context.packageManager.getLaunchIntentForPackage(TAILSCALE)?.let { openIntentOrAppInfo(context, it) } ?: openAppInfo(context, TAILSCALE)
            })
        }
        TailscaleStatus.CONNECTED -> {
            Para(stringResource(R.string.connections_tailscale_connected))
            Para(stringResource(R.string.connections_always_on_vpn), quiet = true, top = 4.dp)
            Box(Modifier.fillMaxWidth()) {
                QuietButton(stringResource(R.string.connections_open_vpn_settings), { openIntentOrAppInfo(context, Intent(Settings.ACTION_VPN_SETTINGS)) }, edge = QuietEdge.START)
            }
        }
    }
}

internal const val TAILSCALE = "com.tailscale.ipn"

@StringRes
private fun EventKind.toWhenText(): Int = when (this) {
    EventKind.POWER_CONNECTED -> R.string.connections_event_power_connected
    EventKind.POWER_DISCONNECTED -> R.string.connections_event_power_disconnected
    EventKind.BATTERY_LOW -> R.string.connections_event_battery_low
    EventKind.BATTERY_OKAY -> R.string.connections_event_battery_okay
    EventKind.SCREEN_ON -> R.string.connections_event_screen_on
    EventKind.SCREEN_OFF -> R.string.connections_event_screen_off
    EventKind.UNLOCKED -> R.string.connections_event_unlocked
    EventKind.NETWORK_CONNECTED -> R.string.connections_event_network_connected
    EventKind.NETWORK_LOST -> R.string.connections_event_network_lost
    EventKind.BLUETOOTH_CONNECTED -> R.string.connections_event_bluetooth_connected
    EventKind.BLUETOOTH_DISCONNECTED -> R.string.connections_event_bluetooth_disconnected
    EventKind.NOTIFICATION_POSTED -> R.string.connections_event_notification_posted
    EventKind.NOTIFICATION_REMOVED -> R.string.connections_event_notification_removed
    EventKind.SMS_RECEIVED -> R.string.connections_event_sms_received
    EventKind.CALL_STATE -> R.string.connections_event_call_state
    EventKind.APP_FOREGROUND -> R.string.connections_event_app_foreground
    EventKind.GEOFENCE_ENTER -> R.string.connections_event_geofence_enter
    EventKind.GEOFENCE_EXIT -> R.string.connections_event_geofence_exit
    EventKind.LOCATION -> R.string.connections_event_location
    EventKind.BOOT -> R.string.connections_event_boot
}

internal fun triggerWhen(t: Triggers.Trigger, getText: (Int, List<Any>) -> String, clockText: (LocalTime) -> String): String {
    val base = when (t.cron) {
        null -> getText(EventKind.find(t.on)?.toWhenText() ?: R.string.connections_event_other, emptyList())
        else -> toScheduleText(CronShape.toShape(t.cron), getText, clockText)
    }
    return if (t.filter.isEmpty()) base else getText(R.string.connections_trigger_when_if, listOf(base))
}

internal data class TriggerRule(@StringRes val label: Int, val rule: String)

internal fun listTriggerRules(t: Triggers.Trigger, getText: (Int, List<Any>) -> String): List<TriggerRule> = buildList {
    when (t.cron) {
        null -> if (EventKind.find(t.on) == null) add(TriggerRule(R.string.connections_trigger_event, t.on))
        else -> if (CronShape.toShape(t.cron) == CronShape.Custom) add(TriggerRule(R.string.connections_trigger_schedule, t.cron))
    }
    if (t.filter.isNotEmpty()) add(TriggerRule(R.string.connections_trigger_conditions, t.filter.joinToString("\n")))
}

internal fun triggerDoes(res: Resources, t: Triggers.Trigger): String =
    if (t.action == "webhook") {
        res.getString(R.string.connections_trigger_webhook, BrokerLog.catchAndRecordFailure("Webhook target URI parsing failed") { java.net.URI(t.target).host }.getOrNull() ?: t.target)
    } else {
        res.getString(R.string.connections_trigger_script)
    }

internal fun triggerRuns(t: Triggers.Trigger, getText: (Int, List<Any>) -> String): String =
    if (t.lastRun == null) getText(R.string.connections_trigger_not_run, emptyList())
    else getText(toCountedStringId(R.string.connections_runs_one, R.string.connections_runs_other, t.runs), listOf(t.runs))

internal fun triggerLine(res: Resources, t: Triggers.Trigger, clockText: (LocalTime) -> String) =
    res.getString(R.string.connections_trigger_line, triggerWhen(t, res::getStringWithArgs, clockText), triggerDoes(res, t), date(t.created), triggerRuns(t, res::getStringWithArgs))
