package app.receptor.broker.ui.screens.agent

import android.text.format.Formatter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.R
import app.receptor.uikit.sheet.ConfirmSheet
import app.receptor.uikit.sheet.SheetAction
import app.receptor.uikit.sheet.SheetFields
import app.receptor.uikit.sheet.SheetLead
import app.receptor.broker.ui.getStringWithArgs
import receptor.core.auth.Connection
import receptor.core.policy.AgentRemoval

internal sealed interface DisconnectWho {
    data class One(val name: String) : DisconnectWho

    data class Many(val count: Int) : DisconnectWho

    companion object {
        fun build(conns: List<Connection>): DisconnectWho = conns.singleOrNull()?.let { One(it.name) } ?: Many(conns.size)
    }
}

internal fun buildDisconnectTitle(who: DisconnectWho, getText: (Int, List<Any>) -> String): String = when (who) {
    is DisconnectWho.One -> getText(R.string.home_disconnect_one_title, listOf(who.name))
    is DisconnectWho.Many ->
        if (who.count == 2) getText(R.string.home_disconnect_both_title, emptyList())
        else getText(R.string.home_disconnect_all_title, listOf(who.count))
}

internal fun buildDisconnectLead(who: DisconnectWho, getText: (Int, List<Any>) -> String): String = when (who) {
    is DisconnectWho.One -> getText(R.string.home_disconnect_one_line, emptyList())
    is DisconnectWho.Many -> getText(R.string.home_disconnect_many_line, emptyList())
}

internal fun listDisconnectFacts(removal: AgentRemoval, formatSize: (Long) -> String, getText: (Int, List<Any>) -> String): List<Pair<String, String>> =
    listOfNotNull(
        removal.sandbox?.let { sandbox ->
            getText(R.string.sandbox_row_sandbox, emptyList()) to when (sandbox) {
                is AgentRemoval.Sandbox.Measured -> getText(R.string.connections_remove_sandbox_size, listOf(formatSize(sandbox.bytes)))
                AgentRemoval.Sandbox.Unmeasured -> getText(R.string.connections_remove_sandbox, emptyList())
            }
        },
        removal.deletedTriggers?.let { getText(R.string.connections_triggers_title, emptyList()) to getText(R.string.connections_remove_triggers, listOf(it)) },
        removal.stoppedJobs?.let { jobs ->
            getText(R.string.sandbox_row_running_jobs, emptyList()) to when (jobs) {
                is AgentRemoval.StoppedJobs.Counted -> getText(R.string.sandbox_jobs_stopped, listOf(jobs.count))
                AgentRemoval.StoppedJobs.Uncounted -> getText(R.string.connections_remove_jobs_stopped, emptyList())
            }
        },
    )

@Composable
internal fun DisconnectSheet(who: DisconnectWho, removal: AgentRemoval, onDismiss: () -> Unit, onDisconnect: () -> Unit) {
    val context = LocalContext.current
    val getText = context::getStringWithArgs
    ConfirmSheet(
        buildDisconnectTitle(who, getText),
        SheetAction(stringResource(R.string.common_disconnect), SheetAction.Kind.DESTRUCTIVE, onDisconnect),
        onDismiss,
    ) {
        SheetLead(buildDisconnectLead(who, getText))
        SheetFields(listDisconnectFacts(removal, { Formatter.formatShortFileSize(context, it) }, getText))
    }
}

@Composable
internal fun DisconnectAgentSheet(app: BrokerApp, conn: Connection, onDismiss: () -> Unit, onDisconnected: () -> Unit = {}) {
    val removal = remember(conn) { OwnerPermissions.getRemoval(app, conn.id) }
    DisconnectSheet(DisconnectWho.One(conn.name), removal, onDismiss) {
        OwnerPermissions.removeAgent(app, conn.id)
        onDisconnected()
    }
}

@Composable
internal fun DisconnectAllSheet(app: BrokerApp, conns: List<Connection>, onDismiss: () -> Unit) {
    LaunchedEffect(conns.isEmpty()) { if (conns.isEmpty()) onDismiss() }
    if (conns.isEmpty()) return
    val removal = remember(conns) { AgentRemoval.buildWithoutSandboxes(conns.map { OwnerPermissions.getRemoval(app, it.id) }) }
    DisconnectSheet(DisconnectWho.build(conns), removal, onDismiss) { app.disconnectAll() }
}
