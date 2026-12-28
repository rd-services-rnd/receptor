package app.receptor.broker.ui.screens.settings

import app.receptor.broker.agents.listSignedOutAgentIds
import app.receptor.uikit.R as KitR
import app.receptor.uikit.control.ButtonPair
import app.receptor.uikit.control.OutlinedButton
import app.receptor.uikit.control.TonalButton
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.Para
import app.receptor.uikit.page.Tone
import app.receptor.uikit.page.Trailing
import app.receptor.uikit.sheet.rememberResumeCount
import app.receptor.uikit.theme.Dimens
import app.receptor.broker.apps.openIntentOrAppInfo
import app.receptor.broker.ui.*
import receptor.core.abilities.AbilityId
import receptor.core.history.HistoryEvent
import receptor.core.auth.Connection
import android.content.Intent
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.connection.ProcessExits
import app.receptor.broker.R
import app.receptor.broker.connection.DoctorProbe
import receptor.core.doctor.DeveloperOptions
import receptor.core.doctor.DoctorReport
import receptor.core.toAndList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import app.receptor.broker.ui.screens.agent.EndedAccess
import app.receptor.broker.ui.screens.connect.ReconnectFacts
import app.receptor.broker.ui.screens.connect.buildListeningChecks
import app.receptor.broker.ui.screens.connect.getReconnectFacts
import app.receptor.broker.ui.screens.connect.handleReconnect
import app.receptor.broker.ui.screens.connect.isGatewayAddressChosen
import app.receptor.broker.commands.Status
import receptor.core.doctor.ChildProcessLimit
import app.receptor.broker.ui.screens.setup.batteryFree

internal data class Check(val text: String, val tone: Tone, val fix: String? = null, val onFix: (() -> Unit)? = null)

private const val REPORT_HISTORY_LIMIT = 500

internal fun buildReportLines(
    checks: List<Check>,
    history: List<HistoryEvent>,
    title: String,
    format: (Check) -> String,
) = buildString {
    checks.forEach { appendLine(format(it)) }
    appendLine(title)
    history.takeLast(REPORT_HISTORY_LIMIT).forEach { appendLine(it.toRow()) }
}

private fun checks(app: BrokerApp, context: android.content.Context, nav: Nav, restart: () -> Unit): List<Check> {
    val out = mutableListOf<Check>()
    fun t(id: Int, vararg args: Any): String = context.getString(id, *args)
    val s = app.shell.status()
    out += buildConnectionCheck(s.condition, { context.getString(it) }, { span(it, context::getStringWithArgs) }, restart)
    if (s.running) out += buildListeningChecks(s.takenPorts, s.tailnetIp, context::getStringWithArgs, restart)
    if (isGatewayAddressChosen(app)) out += buildAddressCheck(app, context, nav, s)
    out += buildAgentSignInChecks(app, context, nav)
    out += buildBatteryCheck(batteryFree(app), { context.getString(it) }) { openBatteryDialog(context) }
    findChildProcessCheck(s.isCodeInstalled, { Status.childProcessLimit(context) }, context::getStringWithArgs) {
        openDeveloperOptions(context)
    }?.let(out::add)
    val facts = Abilities.getGrantFacts(app)
    val chosen = Abilities.listChosen(app)
    val kept = Abilities.listUsable(facts, chosen).filter { a -> a.id != AbilityId.HEALTH && a.parts.none { it.shell } }
    if (kept.isNotEmpty()) {
        out += Check(context.resources.getCountedString(R.string.settings_check_still_has_access_one, R.string.settings_check_still_has_access_other, kept.size, kept.map { it.name }.toAndList()), Tone.Ok)
    }
    Abilities.listNeedingAccess(facts, chosen).forEach { a -> out += Check(t(R.string.settings_check_needs_access, a.name), Tone.Ask, t(R.string.abilities_allow)) { nav.pushAndroidAccess(a.id) } }
    ProcessExits.findLast(app)?.let { out += Check(buildLastStopText(context, it), Tone.Ok) }
    return out
}

internal fun findChildProcessCheck(
    installed: Boolean,
    readLimit: () -> ChildProcessLimit,
    text: (Int, List<Any>) -> String,
    fix: () -> Unit,
): Check? {
    if (!installed) return null
    return when (readLimit()) {
        ChildProcessLimit.OFF -> Check(text(R.string.settings_check_helpers_free, emptyList()), Tone.Ok)
        ChildProcessLimit.LIMITED -> Check(
            text(R.string.settings_check_helpers_limited, listOf(ChildProcessLimit.MAX_PROCESSES)),
            Tone.Ask, text(R.string.settings_fix, emptyList()), fix,
        )
        ChildProcessLimit.UNKNOWN -> null
    }
}

private fun buildAgentSignInChecks(app: BrokerApp, context: android.content.Context, nav: Nav): List<Check> {
    val conns = app.auth.connections()
    if (conns.isEmpty()) return emptyList()
    val signedOutIds = listSignedOutAgentIds(app, conns)
    if (signedOutIds.isEmpty()) return listOf(Check(context.getString(R.string.settings_check_agents_signed_in), Tone.Ok))
    return conns.filter { it.id in signedOutIds }.map { conn ->
        buildSignedOutCheck(conn, nav, { getReconnectFacts(app) }, context::getStringWithArgs)
    }
}

internal fun buildSignedOutCheck(
    conn: Connection,
    nav: Nav,
    getReconnectFacts: () -> ReconnectFacts,
    getText: (Int, List<Any>) -> String,
): Check = Check(
    getText(EndedAccess.toEndedAccess(conn).check, listOf(conn.name)),
    Tone.Danger,
    getText(EndedAccess.toEndedAccess(conn).action, emptyList()),
) {
    handleReconnect(conn, nav, getReconnectFacts())
}

private fun buildLastStopText(context: android.content.Context, last: ProcessExits.Last): String {
    val why = last.exit?.ownerText ?: R.string.settings_stop_other
    return context.getString(R.string.settings_last_stop, ago(last.atMs, context::getStringWithArgs), context.getString(why))
}

internal fun isDeveloperOptionsEnabled(context: android.content.Context): Boolean =
    DeveloperOptions.isEnabled(
        BrokerLog.catchAndRecordFailure("Developer options setting lookup failed") {
            AndroidSettings.Global.getInt(context.contentResolver, AndroidSettings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0)
        }.getOrDefault(0),
    )

private fun openDeveloperOptions(context: android.content.Context) {
    val intents = DeveloperOptions.toIntentActions(isDeveloperOptionsEnabled(context)).map(::Intent)
    openIntentOrAppInfo(context, intents.first(), *intents.drop(1).toTypedArray())
}

private class Diagnosis(val checks: List<Check>, val isPaused: Boolean, val phoneCheck: String)

private fun getDiagnosis(app: BrokerApp, context: android.content.Context, nav: Nav, restart: () -> Unit) = Diagnosis(
    checks = checks(app, context, nav, restart),
    isPaused = app.access.isPaused(),
    phoneCheck = DoctorReport(DoctorProbe.getFacts(app)).toText(),
)

@Composable
fun DiagnosticsScreen(app: BrokerApp, nav: Nav, tick: Long) {
    val context = LocalContext.current
    val resumed = rememberResumeCount()
    val run = rememberDiagnosticsRun(app)
    val diagnosis by produceState<Diagnosis?>(null, tick, resumed, run.finished) {
        value = withContext(Dispatchers.IO) { getDiagnosis(app, context, nav, run::restart) }
    }
    Page(stringResource(R.string.settings_diagnostics), nav) {
        Gap(8.dp)
        diagnosis?.let { DiagnosisResult(app, nav, run, it) } ?: Para(stringResource(R.string.settings_checking), quiet = true)
    }
}

@Composable
private fun DiagnosisResult(app: BrokerApp, nav: Nav, run: DiagnosticsRun, diagnosis: Diagnosis) {
    val context = LocalContext.current
    Group {
        diagnosis.checks.sortedByDescending { it.tone.needsAttention }.forEach { check ->
            item {
                val fix = if (check.fix != null && check.onFix != null) Trailing.Pill(check.fix, onClick = check.onFix) else null
                ListRow(check.text, status = check.tone, trailing = fix)
            }
        }
    }
    Gap(Dimens.section)
    val canAct = !diagnosis.isPaused && run.busy == null
    ButtonPair(
        first = {
            val label = if (run.busy == DiagnosticsBusy.CHECKING) DiagnosticsBusy.CHECKING.label else R.string.settings_run_again
            TonalButton(stringResource(label), run::checkAgain, enabled = canAct)
        },
        second = {
            val label = if (run.busy == DiagnosticsBusy.RESTARTING) DiagnosticsBusy.RESTARTING.label else R.string.settings_fix_restart
            OutlinedButton(stringResource(label), run::restart, enabled = canAct)
        },
    )
    val note = when {
        diagnosis.isPaused -> R.string.settings_actions_paused
        run.hasNoAnswer -> R.string.settings_no_answer_yet
        else -> null
    }
    note?.let { Para(stringResource(it), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, quiet = true, top = 8.dp) }
    Gap(Dimens.section)
    Group {
        item {
            ListRow(stringResource(R.string.connection_history_title)) {
                nav.push(Route.ConnectionHistory)
            }
        }
        item {
            ListRow(stringResource(R.string.settings_copy_report), trailing = Trailing.Copy) {
                copyReport(app, context, diagnosis.checks)
            }
        }
        item {
            ListRow(stringResource(R.string.settings_copy_phone_check), trailing = Trailing.Copy) {
                copy(context, context.getString(R.string.settings_copy_phone_check), diagnosis.phoneCheck)
            }
        }
    }
}

private fun copyReport(app: BrokerApp, context: android.content.Context, list: List<Check>) {
    val text = buildString {
        appendLine(versionLine(context, context.getString(R.string.settings_receptor), context.packageName))
        appendLine(context.getString(R.string.settings_report_android, Build.VERSION.RELEASE, Build.VERSION.SDK_INT.toString(), Build.MANUFACTURER, Build.MODEL))
        appendLine(context.getString(if (app.access.isPaused()) R.string.settings_report_paused else R.string.settings_report_on))
        append(buildReportLines(list, app.connectionHistory.events.value, context.getString(R.string.connection_history_title)) {
            val status = when (it.tone) {
                Tone.Ok -> R.string.settings_report_ok
                Tone.Ask -> KitR.string.settings_report_attention
                Tone.Danger -> KitR.string.settings_report_problem
            }
            context.getString(R.string.settings_report_check, context.getString(status), it.text)
        })
    }
    copy(context, context.getString(R.string.settings_diagnostics), text)
}
