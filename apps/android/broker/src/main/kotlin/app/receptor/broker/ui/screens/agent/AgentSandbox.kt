package app.receptor.broker.ui.screens.agent

import app.receptor.uikit.R as KitR
import android.text.format.Formatter
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxWidth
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
import app.receptor.broker.BrokerApp
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.R
import app.receptor.broker.sandbox.SandboxSetups
import app.receptor.uikit.control.ButtonStack
import app.receptor.uikit.sheet.ConfirmDialog
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.broker.ui.Nav
import app.receptor.broker.ui.toInternetLabel
import app.receptor.uikit.control.OutlinedButton
import app.receptor.uikit.page.Para
import app.receptor.broker.ui.PermissionAsker
import app.receptor.uikit.page.RadioGroup
import app.receptor.uikit.page.RadioRow
import app.receptor.broker.ui.Route
import app.receptor.uikit.page.SectionLabel
import app.receptor.uikit.sheet.Sheet
import app.receptor.uikit.sheet.SheetAction
import app.receptor.uikit.sheet.SheetTitle
import app.receptor.uikit.control.TonalButton
import app.receptor.broker.ui.countedStringResource
import app.receptor.uikit.sheet.rememberResumeCount
import app.receptor.broker.ui.toNoSandboxText
import receptor.core.modules.DeclaredGrant
import receptor.core.modules.ModuleDeclarationLimits
import receptor.core.modules.ModuleQuote
import receptor.core.policy.AgentChange
import receptor.core.policy.AgentRecord
import receptor.core.policy.InternetAccess
import receptor.core.policy.ModeView
import receptor.core.sandbox.SandboxLimit
import receptor.core.sandbox.SandboxPlan

@Composable
internal fun ReadSandboxUsage(app: BrokerApp, connectionId: String, tick: Long) {
    val resumed = rememberResumeCount()
    val slot = remember(tick, connectionId) { app.sandboxStore.find(connectionId)?.slot }
    LaunchedEffect(connectionId, resumed, slot) { app.sandboxUsages.read(connectionId) }
}

@StringRes
internal fun toProgressText(progress: SandboxSetups.Progress): Int = when (progress) {
    SandboxSetups.Progress.MovingFiles -> R.string.sandbox_moving
    is SandboxSetups.Progress.Failed -> when (progress.failure) {
        SandboxSetups.Failure.NO_SLOT -> R.string.sandbox_failed_no_slot
        SandboxSetups.Failure.MOVE -> R.string.sandbox_failed_move
        SandboxSetups.Failure.STOPPED -> R.string.sandbox_failed_stopped
        SandboxSetups.Failure.AGENT_CHANGED -> R.string.sandbox_failed_agent_changed
    }
}

@Composable
internal fun AgentSandboxStatus(
    app: BrokerApp,
    connectionId: String,
    agentName: String,
    record: AgentRecord,
    tick: Long,
) {
    val progress = remember(tick) { app.sandboxSetups.findProgress(connectionId) }
    val canRetry = remember(tick) { app.sandboxSetups.canRetry(connectionId) }
    val assignment = remember(tick) { app.sandboxStore.find(connectionId) }
    val setupPlan = remember(tick) { OwnerPermissions.getSandboxSetupPlan(app, connectionId) }
    if (progress != null) {
        Para(stringResource(toProgressText(progress), agentName), quiet = progress !is SandboxSetups.Progress.Failed, top = Dimens.labelGap)
        if (progress is SandboxSetups.Progress.Failed) {
            Gap(Dimens.labelGap)
            ButtonStack {
                if (canRetry) TonalButton(stringResource(KitR.string.common_try_again), {
                    app.sandboxSetups.retry(connectionId)
                }, Modifier.fillMaxWidth())
                OutlinedButton(stringResource(KitR.string.common_close), {
                    app.sandboxSetups.clearFailure(connectionId)
                }, Modifier.fillMaxWidth())
            }
        }
        return
    }
    if (!record.settings.code.runsCode || assignment != null) return
    Para(stringResource(R.string.sandbox_not_installed, agentName), top = Dimens.labelGap)
    if (setupPlan is SandboxPlan.Refuse) {
        Para(stringResource(toNoSandboxText(setupPlan.code)), quiet = true, top = Dimens.labelGap)
        return
    }
    Gap(Dimens.labelGap)
    TonalButton(stringResource(R.string.sandbox_set_up), { OwnerPermissions.startSandboxSetup(app, connectionId) }, Modifier.fillMaxWidth())
}

@Composable
internal fun KeptSandboxSection(app: BrokerApp, connectionId: String, agentName: String, tick: Long) {
    val kept = remember(tick) { app.sandboxStore.findKept(connectionId) } ?: return
    var deleting by rememberSaveable { mutableStateOf(false) }
    SectionLabel(stringResource(R.string.sandbox_row_sandbox))
    Group {
        item {
            ListRow(
                stringResource(R.string.sandbox_kept_files),
                subtitle = stringResource(R.string.sandbox_keep_line, agentName),
                onClick = { deleting = true },
            )
        }
    }
    if (deleting) {
        val action = SheetAction(stringResource(R.string.sandbox_delete), SheetAction.Kind.DESTRUCTIVE) {
            OwnerPermissions.deleteKeptSandbox(app, connectionId)
        }
        ConfirmDialog(
            stringResource(R.string.sandbox_kept_delete_title, agentName),
            stringResource(R.string.sandbox_delete_line),
            action,
            onDismiss = { deleting = false },
        )
    }
}

@Composable
private fun toUsageLine(app: BrokerApp, connectionId: String, internet: InternetAccess, tick: Long, grant: DeclaredGrant?): String {
    val context = LocalContext.current
    val usage = remember(tick) { app.sandboxUsages.findLast(connectionId) }
    return buildList {
        val label = grant?.choices?.singleOrNull { it.id == internet.key }?.title
        add(label?.let { ModuleQuote.singleLine(it, ModuleDeclarationLimits.MAX_TITLE_CODE_POINTS) } ?: stringResource(toInternetLabel(internet)))
        usage?.let { add(stringResource(R.string.sandbox_used, Formatter.formatShortFileSize(context, it.totalBytes))) }
        usage?.takeIf { it.runningJobs > 0 }?.let {
            add(countedStringResource(R.string.sandbox_jobs_running_one, R.string.sandbox_jobs_running_other, it.runningJobs, it.runningJobs))
        }
    }.joinToString(USAGE_SEPARATOR)
}

@Composable
internal fun SandboxSection(app: BrokerApp, nav: Nav, asker: PermissionAsker, connectionId: String, agentName: String, record: AgentRecord, tick: Long) {
    val code = record.settings.code
    if (!code.runsCode) return
    val internet = record.settings.internet
    val grant = remember(tick) {
        app.modules.listInstalled().mapNotNull { it.findApprovedGrant(InternetAccess.STATUS_KEY) }.singleOrNull()
    }
    ReadSandboxUsage(app, connectionId, tick)
    val limit = remember(tick) { app.prefs.getSandboxLimit(connectionId) }
    val allowedSites = remember(tick) { app.prefs.allowedSites() }
    val blockedSites = remember(tick) { app.prefs.blockedSites() }
    val usage = remember(tick) { app.sandboxUsages.findLast(connectionId) }
    var choosingInternet by rememberSaveable { mutableStateOf(false) }
    var choosingLimit by rememberSaveable { mutableStateOf(false) }
    SectionLabel(stringResource(R.string.sandbox_row_sandbox))
    Group {
        item {
            ListRow(
                grant?.let { ModuleQuote.singleLine(it.label.title, ModuleDeclarationLimits.MAX_TITLE_CODE_POINTS) }
                    ?: stringResource(R.string.sandbox_internet),
                subtitle = toUsageLine(app, connectionId, internet, tick, grant),
                onClick = { choosingInternet = true },
            )
        }
        item {
            ListRow(
                stringResource(R.string.sandbox_limit),
                subtitle = stringResource(R.string.sandbox_limit_value, limit.gigabytes),
                onClick = { choosingLimit = true },
            )
        }
    }
    if (choosingInternet) {
        SandboxInternetSheet(
            agentName = agentName,
            current = internet,
            isCustomMode = record.view is ModeView.Custom,
            usage = usage,
            allowed = allowedSites,
            blocked = blockedSites,
            asker = asker,
            onDismiss = { choosingInternet = false },
            onEditSites = {
                choosingInternet = false
                nav.pushOrReturnTo(Route.AllowedSites)
            },
            onSave = { selected ->
                choosingInternet = false
                asker.askAgent(
                    connectionId,
                    agentName,
                    AgentChange.SetInternet(selected),
                    confirmInternet = needsInternetSecondSheet(internet, selected),
                )
            },
        )
    }
    if (choosingLimit) SandboxLimitSheet(agentName, limit, { choosingLimit = false }) { asker.askSandboxLimit(connectionId, agentName, it) }
}

@Composable
private fun SandboxLimitSheet(agentName: String, current: SandboxLimit, onDismiss: () -> Unit, onChoose: (SandboxLimit) -> Unit) {
    Sheet(onDismiss) {
        SheetTitle(stringResource(R.string.sandbox_limit_title, agentName))
        Para(stringResource(R.string.sandbox_limit_line, agentName), quiet = true, top = Dimens.labelGap)
        Gap(Dimens.section)
        RadioGroup {
            SandboxLimit.entries.forEach { limit ->
                item {
                    RadioRow(stringResource(R.string.sandbox_limit_value, limit.gigabytes), limit == current, onSelect = {
                        onDismiss()
                        onChoose(limit)
                    })
                }
            }
        }
    }
}

private const val USAGE_SEPARATOR = " · "
