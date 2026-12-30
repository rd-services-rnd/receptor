package app.receptor.broker.ui.screens.agent

import app.receptor.uikit.control.ButtonPair
import app.receptor.uikit.control.DestructiveButton
import app.receptor.uikit.control.TonalButton
import app.receptor.uikit.page.Banner
import app.receptor.uikit.page.BannerAction
import app.receptor.uikit.page.BannerTone
import app.receptor.uikit.page.BarAction
import app.receptor.uikit.page.EmptyState
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.Para
import app.receptor.uikit.page.SectionLabel
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.Glyphs
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.receptor.broker.approval.Approvals
import app.receptor.broker.BrokerApp
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.R
import app.receptor.broker.approval.ApprovalFlows
import app.receptor.broker.ui.*
import receptor.core.auth.Connection
import receptor.core.auth.ConnectionKind
import receptor.core.auth.SignInPath
import receptor.core.connect.SignInCollection
import receptor.core.connection.findLastUsedAt
import receptor.core.policy.ModeText
import app.receptor.broker.ui.screens.connect.pushReconnect

private const val AGENT_PHONES_PATH = "/devices"
private const val AGENTS_PATH = "/agents"

internal fun toAgentsUrl(gateway: String): String = gateway + AGENTS_PATH

internal fun findAgentPhonesUrl(conn: Connection, isSignedIn: Boolean, gateway: String): String? {
    if (!isSignedIn || conn.kind != ConnectionKind.OAuth || conn.path != SignInPath.ReceptorAddress) return null
    if (conn.via != ApprovalFlows.viaOf(gateway, conn.path, emptySet())) return null
    return gateway + AGENT_PHONES_PATH
}

internal fun toAgentLine(conn: Connection, isSignedIn: Boolean, isPaused: Boolean, wasNeverCollected: Boolean, getText: (Int, List<Any>) -> String): String {
    val client = Approvals.hostOf(conn.redirectUri) ?: conn.clientName
    val connected = date(conn.createdAt)
    val lastUsedAt = conn.findLastUsedAt()
    return when {
        !isSignedIn -> getText(EndedAccess.toEndedAccess(conn).line, listOf(client, connected))
        isPaused -> getText(R.string.connections_line_paused, listOf(client, connected))
        lastUsedAt != null -> getText(R.string.connections_line_used, listOf(client, connected, ago(lastUsedAt, getText)))
        wasNeverCollected -> getText(R.string.connections_line_approved, listOf(client, connected))
        else -> getText(R.string.connections_line_not_used, listOf(client, connected))
    }
}

@Composable
fun ConnectionScreen(app: BrokerApp, nav: Nav, id: String, tick: Long) {
    val context = LocalContext.current
    val res = context.resources
    val conn = remember(tick) { app.auth.connections().firstOrNull { it.id == id } }
    val triggers = remember(tick) { app.triggers.list(id) }
    var renaming by rememberSaveable { mutableStateOf(false) }
    var removing by rememberSaveable { mutableStateOf(false) }
    var openTrigger by rememberSaveable { mutableStateOf<String?>(null) }
    val resume = rememberAgentResume(app)

    if (conn == null) {
        Page(stringResource(R.string.connections_connection), nav) {
            Gap(Dimens.stackGap)
            EmptyState(stringResource(R.string.connections_disconnected))
        }
        return
    }
    val record = remember(tick) { OwnerPermissions.findAgent(app, id) }
    val isSignedIn = remember(tick) { app.auth.isSignedIn(id) }
    val phonesUrl = findAgentPhonesUrl(conn, isSignedIn, app.relayChoice.gateway)
    val agentPaused = remember(tick) { app.agentPauses.isPaused(id) }
    val wasNeverCollected = remember(tick) { SignInCollection.wasNeverCollected(conn, app.shell.status().readyConnections, app.clock.now()) }

    Page(conn.name, nav, action = BarAction(Glyphs.edit, stringResource(R.string.connections_rename)) { renaming = true }, buttons = {
        val disconnect = @Composable { DestructiveButton(stringResource(R.string.common_disconnect), { removing = true }, Modifier.fillMaxWidth()) }
        if (agentPaused) disconnect()
        else ButtonPair(first = { TonalButton(stringResource(R.string.connections_pause), { app.agentPauses.pause(id) }) }, second = disconnect)
    }) {
        Para(toAgentLine(conn, isSignedIn, agentPaused, wasNeverCollected, res::getStringWithArgs), quiet = true)
        val key = conn.kind as? ConnectionKind.Key
        key?.let(app.auth::findKeyExpiryMs)?.let { Para(stringResource(R.string.key_expires, date(it))) }
        if (!isSignedIn) {
            val ended = EndedAccess.toEndedAccess(conn)
            Banner(
                stringResource(R.string.agent_signed_out_title, conn.name),
                modifier = Modifier.padding(top = Dimens.labelGap),
                text = stringResource(ended.text),
                tone = BannerTone.Danger,
                actions = ended.buildActions(
                    renew = { pushReconnect(app, nav, conn) },
                    disconnect = { removing = true },
                    getText = res::getStringWithArgs,
                ),
            )
        }
        if (agentPaused) {
            Banner(
                stringResource(R.string.common_paused),
                modifier = Modifier.padding(top = Dimens.labelGap),
                tone = BannerTone.Info,
                actions = listOf(BannerAction(stringResource(R.string.connections_resume)) { resume(conn) }),
            )
        }
        record?.let { r ->
            SectionLabel(stringResource(R.string.connections_mode))
            Group {
                item {
                    ListRow(ModeText.toTitle(r.view), subtitle = ModeText.toSubtitle(r.view, app.features), onClick = { nav.push(Route.Mode(id)) })
                }
            }
            AgentSandboxStatus(
                app,
                id,
                conn.name,
                r,
                tick,
            )
            KeptSandboxSection(app, id, conn.name, tick)
        }
        ReadSandboxUsage(app, id, tick)
        ConnectionAbilities(app, nav, conn, tick)

        if (triggers.isNotEmpty()) {
            SectionLabel(stringResource(R.string.connections_triggers_title))
            Para(stringResource(R.string.connections_triggers_line), quiet = true, modifier = Modifier.padding(bottom = Dimens.labelGap))
            Group {
                triggers.forEach { t ->
                    item { ListRow(t.name, subtitle = triggerLine(res, t) { clockAt(context, it) }, onClick = { openTrigger = t.id }) }
                }
            }
        }

        Gap(Dimens.inset)
        Group {
            if (phonesUrl != null) item {
                ListRow(stringResource(R.string.connections_manage_phones), onClick = { openUrl(context, phonesUrl) })
            }
            item { ListRow(stringResource(R.string.connections_activity_from, conn.name), onClick = { nav.push(Route.Activity(connectionId = id)) }) }
        }
    }

    if (removing) {
        DisconnectAgentSheet(app, conn, onDismiss = { removing = false }, onDisconnected = { nav.pop() })
    }

    if (renaming) RenameSheet(app, conn) { renaming = false }

    triggers.firstOrNull { it.id == openTrigger }?.let { TriggerSheet(app, it) { openTrigger = null } }
}
