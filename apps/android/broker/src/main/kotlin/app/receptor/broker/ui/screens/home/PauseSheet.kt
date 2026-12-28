package app.receptor.broker.ui.screens.home

import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.RadioGroup
import app.receptor.uikit.page.RadioRow
import app.receptor.uikit.sheet.ConfirmSheet
import app.receptor.uikit.sheet.SheetAction
import app.receptor.uikit.sheet.SheetLead
import app.receptor.uikit.theme.Dimens
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.ui.*
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import receptor.core.auth.Connection
import receptor.core.policy.PausedBy

private val pauseTargetSaver = listSaver<PauseTarget, String>(
    save = { target -> if (target is PauseTarget.Agent) listOf(target.id) else emptyList() },
    restore = { saved -> saved.firstOrNull()?.let(PauseTarget::Agent) ?: PauseTarget.Everything },
)

@Composable
internal fun PauseSheet(
    app: BrokerApp,
    agents: List<Connection>,
    modes: Map<String, String>,
    pausedIds: Set<String>,
    tick: Long,
    onDismiss: () -> Unit,
) {
    var choice by rememberSaveable(stateSaver = pauseTargetSaver) { mutableStateOf<PauseTarget>(PauseTarget.Everything) }
    val context = LocalContext.current
    val target = PauseChoices.resolve(choice, agents, pausedIds)
    val selected = (target as? PauseTarget.Agent)?.let { PauseChoices.findAgent(it, agents, pausedIds) }
    val counts = listRunningJobCounts(app, agents, tick)
    val action = when (selected) {
        null -> SheetAction(stringResource(R.string.pause_everything_action), SheetAction.Kind.PLAIN) {
            app.pause(PausedBy.HERE)
        }
        else -> SheetAction(stringResource(R.string.pause_agent_action, selected.name), SheetAction.Kind.PLAIN) {
            app.agentPauses.pause(selected.id)
        }
    }
    ConfirmSheet(stringResource(R.string.connections_pause), action, onDismiss, hasOwnScroll = true) {
        SheetLead(stringResource(R.string.pause_jobs_line))
        Gap(Dimens.inset)
        RadioGroup(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            item {
                val line = PauseChoices.buildRowLine(
                    PauseChoices.buildEverythingLine(agents.size, context::getStringWithArgs),
                    PauseChoices.findShownTotalJobs(counts),
                    context::getStringWithArgs,
                )
                PauseRow(stringResource(R.string.pause_everything), line, target == PauseTarget.Everything) {
                    choice = PauseTarget.Everything
                }
            }
            agents.zip(counts).forEach { (agent, jobs) ->
                val agentTarget = PauseTarget.Agent(agent.id)
                val canPause = agent.id !in pausedIds
                item {
                    val mode = modes[agent.id]
                    val line = when {
                        canPause -> mode
                        mode == null -> stringResource(R.string.common_paused)
                        else -> stringResource(R.string.connections_paused_mode, mode)
                    }
                    PauseRow(agent.name, PauseChoices.buildRowLine(line, PauseChoices.findShownJobs(jobs), context::getStringWithArgs), target == agentTarget,
                        onSelect = if (canPause) { { choice = agentTarget } } else null)
                }
            }
        }
    }
}

@Composable
private fun PauseRow(title: String, subtitle: String?, isSelected: Boolean, onSelect: (() -> Unit)?) {
    RadioRow(
        title,
        isSelected,
        onSelect,
        subtitle,
        singleLineSubtitle = true,
    )
}

@Composable
private fun listRunningJobCounts(app: BrokerApp, agents: List<Connection>, tick: Long): List<Int?> {
    val assigned = remember(tick, agents) {
        agents.mapNotNull { connection ->
            app.sandboxStore.find(connection.id)?.let { connection.id to it }
        }.toMap()
    }
    val counts by produceState<Map<String, Int?>>(emptyMap(), assigned) {
        value = coroutineScope {
            assigned.values.map { assignment ->
                async { assignment.id to app.sandboxUsages.read(assignment, useLastOnFailure = false)?.runningJobs }
            }.awaitAll().toMap()
        }
    }
    return agents.map { connection ->
        val assignment = assigned[connection.id]
        if (assignment != null) counts[assignment.id] else app.sessions.countRunningJobs(connection.id)
    }
}
