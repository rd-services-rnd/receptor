package app.receptor.broker.ui

import app.receptor.uikit.R as KitR
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Para
import app.receptor.uikit.page.RadioGroup
import app.receptor.uikit.page.RadioRow
import app.receptor.uikit.page.SectionLabel
import app.receptor.uikit.sheet.ConfirmDialog
import app.receptor.uikit.sheet.ConfirmSheet
import app.receptor.uikit.sheet.SheetAction
import app.receptor.uikit.sheet.SheetFields
import app.receptor.uikit.sheet.SheetLead
import app.receptor.uikit.sheet.SheetWarning
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.ReceptorTheme
import android.text.format.Formatter
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.receptor.broker.R
import receptor.core.policy.AgentChange
import receptor.core.policy.AgentMode
import receptor.core.policy.CodeAccess
import receptor.core.policy.InternetAccess
import receptor.core.sandbox.SandboxPlan
import receptor.core.sandbox.SandboxStops
import receptor.core.sandbox.SandboxUsage

class SandboxFilesAsk(val agentName: String, val change: AgentChange, val usage: SandboxUsage?, val stops: SandboxStops, val then: (keepsFiles: Boolean) -> Unit)

class InternetAsk(val usage: SandboxUsage?, val then: () -> Unit)

sealed interface ProgramsStopAsk {
    val then: () -> Unit

    class EveryAgent(override val then: () -> Unit) : ProgramsStopAsk

    class OneAgentKeepingFiles(val agentName: String, override val then: () -> Unit) : ProgramsStopAsk

    class OneAgent(val agentName: String, val sandbox: SandboxPlan, override val then: () -> Unit) : ProgramsStopAsk {
        val movesFiles: Boolean get() = sandbox is SandboxPlan.Ready && sandbox.filesFrom != null
    }
}

internal fun buildProgramsStopText(ask: ProgramsStopAsk, getText: (Int, List<Any>) -> String): String = when (ask) {
    is ProgramsStopAsk.EveryAgent -> getText(R.string.mode_programs_stop_warning, emptyList())
    is ProgramsStopAsk.OneAgentKeepingFiles -> getText(R.string.mode_programs_stop_files_move, listOf(ask.agentName))
    is ProgramsStopAsk.OneAgent -> getText(if (ask.movesFiles) R.string.mode_programs_stop_files_move else R.string.mode_programs_stop_agent, listOf(ask.agentName))
}

@StringRes
fun toNoSandboxText(code: CodeAccess): Int = if (code == CodeAccess.ONLINE) R.string.sandbox_none_online else R.string.sandbox_none_offline

sealed interface SandboxNotice {
    data class NoSlot(val code: CodeAccess) : SandboxNotice

    data class SetupStillRunning(val agentName: String) : SandboxNotice
}

internal fun buildSandboxNoticeText(notice: SandboxNotice, getText: (Int, List<Any>) -> String): String = when (notice) {
    is SandboxNotice.NoSlot -> getText(toNoSandboxText(notice.code), emptyList())
    is SandboxNotice.SetupStillRunning -> getText(R.string.sandbox_setup_still_running, listOf(notice.agentName))
}

@Composable
internal fun SandboxNoticeDialog(notice: SandboxNotice, onDismiss: () -> Unit) {
    val text = buildSandboxNoticeText(notice, LocalContext.current::getStringWithArgs)
    ConfirmDialog(title = null, text, action = null, onDismiss, dismissText = stringResource(KitR.string.common_close))
}

@Composable
internal fun ProgramsStopSheet(ask: ProgramsStopAsk, onDismiss: () -> Unit) {
    val context = LocalContext.current
    ConfirmSheet(title = null, SheetAction(stringResource(R.string.mode_programs_stop_continue), SheetAction.Kind.PLAIN, ask.then), onDismiss) {
        Para(buildProgramsStopText(ask, context::getStringWithArgs), top = Dimens.labelGap)
    }
}

@Composable
internal fun SandboxInternetNote(internet: InternetAccess) {
    when (internet) {
        InternetAccess.OFF -> Unit
        InternetAccess.ALLOWED_SITES -> Para(stringResource(R.string.sandbox_allowed_sites_note), quiet = true, top = Dimens.itemGap)
        InternetAccess.ANY_SITE -> {
            Gap(Dimens.itemGap)
            SheetWarning(stringResource(R.string.sandbox_internet_lead), text = stringResource(R.string.sandbox_internet_line))
        }
    }
}

@Composable
internal fun AnySiteInternetDetails(usage: SandboxUsage?, showsModeChange: Boolean = true) {
    SandboxInternetNote(InternetAccess.ANY_SITE)
    SheetFields(
        listOfNotNull(
            stringResource(R.string.sandbox_row_sandbox) to stringResource(R.string.sandbox_internet_moves),
            usage?.runningJobs?.takeIf { it > 0 }?.let { stringResource(R.string.sandbox_row_running_jobs) to stringResource(R.string.sandbox_jobs_stopped, it) },
            if (showsModeChange) stringResource(R.string.connections_mode) to stringResource(R.string.sandbox_mode_custom) else null,
        ),
    )
}

@Composable
internal fun InternetSheet(ask: InternetAsk, onDismiss: () -> Unit) {
    val action = SheetAction(stringResource(R.string.sandbox_internet_turn_on), SheetAction.Kind.FINGERPRINT, ask.then)
    ConfirmSheet(stringResource(R.string.sandbox_internet_title), action, onDismiss) {
        AnySiteInternetDetails(ask.usage)
    }
}

@Composable
private fun runningJobsText(n: Int) = countedStringResource(R.string.common_running_jobs_one, R.string.common_running_jobs_other, n, n)

@Composable
private fun codeTriggersText(n: Int) = countedStringResource(R.string.sandbox_code_triggers_one, R.string.sandbox_code_triggers_other, n, n)

@Composable
private fun toStopsText(stops: SandboxStops): String? = when (stops) {
    SandboxStops.None -> null
    is SandboxStops.Jobs -> stringResource(R.string.sandbox_stops_one, runningJobsText(stops.count))
    is SandboxStops.CodeTriggers -> stringResource(R.string.sandbox_stops_one, codeTriggersText(stops.count))
    is SandboxStops.JobsAndCodeTriggers -> stringResource(R.string.sandbox_stops_two, runningJobsText(stops.jobs), codeTriggersText(stops.codeTriggers))
}

internal data class SandboxFilesText(val title: String, val action: String)

internal fun toSandboxFilesText(agentName: String, change: AgentChange, getText: (Int, List<Any>) -> String): SandboxFilesText = when (change) {
    is AgentChange.UseMode -> toModeFilesText(agentName, change.mode, getText)
    is AgentChange.NarrowTo -> toModeFilesText(agentName, change.mode, getText)
    is AgentChange.Single -> SandboxFilesText(getText(R.string.mode_stop_code_title, listOf(agentName)), getText(R.string.mode_stop_code, emptyList()))
}

private fun toModeFilesText(agentName: String, mode: AgentMode, getText: (Int, List<Any>) -> String) =
    SandboxFilesText(getText(R.string.mode_fingerprint_mode, listOf(agentName, mode.label)), getText(R.string.mode_move_to, listOf(mode.label)))

@Composable
internal fun SandboxFilesSheet(ask: SandboxFilesAsk, onDismiss: () -> Unit) {
    val c = ReceptorTheme.colors
    val context = LocalContext.current
    var keepsFiles by rememberSaveable { mutableStateOf(true) }
    val text = toSandboxFilesText(ask.agentName, ask.change, context::getStringWithArgs)
    val kind = if (keepsFiles) SheetAction.Kind.PLAIN else SheetAction.Kind.DESTRUCTIVE
    val action = SheetAction(text.action, kind) { ask.then(keepsFiles) }
    ConfirmSheet(text.title, action, onDismiss) {
        toStopsText(ask.stops)?.let { SheetLead(it) }
        ask.usage?.let { SectionLabel(stringResource(R.string.sandbox_files_size, Formatter.formatShortFileSize(context, it.totalBytes)), top = Dimens.inset) } ?: Gap(Dimens.inset)
        RadioGroup {
            item {
                RadioRow(stringResource(R.string.sandbox_keep), keepsFiles, onSelect = { keepsFiles = true }, subtitle = stringResource(R.string.sandbox_keep_line, ask.agentName))
            }
            item {
                val deleteLine = ask.usage?.let {
                    val files = it.fileCount.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                    countedStringResource(R.string.sandbox_delete_files_one, R.string.sandbox_delete_files_other, files, files)
                } ?: stringResource(R.string.sandbox_delete_line)
                RadioRow(stringResource(R.string.sandbox_delete), !keepsFiles, onSelect = { keepsFiles = false }, subtitle = deleteLine)
            }
        }
    }
}
