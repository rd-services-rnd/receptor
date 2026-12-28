package app.receptor.broker.ui

import app.receptor.uikit.R as KitR
import app.receptor.uikit.page.Banner
import app.receptor.uikit.page.Gap
import app.receptor.uikit.sheet.ConfirmSheet
import app.receptor.uikit.sheet.SheetAction
import app.receptor.uikit.sheet.SheetFields
import app.receptor.uikit.sheet.SheetLead
import app.receptor.uikit.sheet.SheetWarning
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.Glyphs
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.ui.screens.agent.StarterSitesOffer
import receptor.core.policy.InternetAccess
import receptor.core.policy.ModeMoveUp

class MoveUpAsk(val agentName: String, val move: ModeMoveUp, val then: (() -> Unit)?)

@StringRes
private fun toLeadText(lead: ModeMoveUp.Lead): Int = when (lead) {
    ModeMoveUp.Lead.ANY_APP_OFFLINE -> R.string.mode_up_lead_any_app
    ModeMoveUp.Lead.WITHOUT_ASKING_ALLOWED_SITES -> R.string.mode_up_lead_without_asking
    ModeMoveUp.Lead.EVERYTHING_ONLINE -> R.string.mode_up_lead_everything
    ModeMoveUp.Lead.CODE_OFFLINE -> R.string.mode_up_lead_code
}

internal fun toMoveUpTitle(agentName: String, target: ModeMoveUp.Target, getText: (Int, List<Any>) -> String): String = when (target) {
    is ModeMoveUp.Target.Mode -> getText(R.string.mode_fingerprint_mode, listOf(agentName, target.mode.label))
    ModeMoveUp.Target.RunCode -> getText(R.string.mode_fingerprint_code, listOf(agentName))
}

internal fun toMoveUpAction(target: ModeMoveUp.Target, getText: (Int, List<Any>) -> String): String = when (target) {
    is ModeMoveUp.Target.Mode -> getText(R.string.mode_move_to, listOf(target.mode.label))
    ModeMoveUp.Target.RunCode -> getText(R.string.common_turn_on, emptyList())
}

internal fun toMoveUpDismissText(canProceed: Boolean): Int = if (canProceed) KitR.string.common_cancel else KitR.string.common_close

@Composable
internal fun MoveUpSheet(ask: MoveUpAsk, asker: PermissionAsker, onDismiss: () -> Unit) {
    val name = ask.agentName
    val move = ask.move
    val context = LocalContext.current
    val app = BrokerApp.of(context)
    val changes by app.changes.collectAsState()
    val allowedSites = remember(changes) { app.prefs.allowedSites() }
    val blockedSites = remember(changes) { app.prefs.blockedSites() }
    val internetCount = toInternetValue(move.internet, allowedSites.size, context::getStringWithArgs)
    val internetValue = when (move.internet) {
        InternetAccess.ALLOWED_SITES -> allowedSites.take(3).joinToString(", ") { it.canonical }.let { preview -> if (preview.isEmpty()) internetCount else "$internetCount\n$preview" }
        InternetAccess.OFF, InternetAccess.ANY_SITE -> internetCount
    }
    val action = ask.then?.let { SheetAction(toMoveUpAction(move.target, context::getStringWithArgs), SheetAction.Kind.FINGERPRINT, it) }
    val dismissText = stringResource(toMoveUpDismissText(action != null))
    ConfirmSheet(
        toMoveUpTitle(name, move.target, context::getStringWithArgs),
        action,
        onDismiss,
        dismissText = dismissText,
    ) {
        SheetLead(stringResource(toLeadText(move.lead), name))
        SheetFields(
            listOfNotNull(
                stringResource(R.string.mode_up_files) to stringResource(R.string.mode_up_files_private, name),
                stringResource(R.string.mode_up_internet) to internetValue,
                stringResource(R.string.mode_up_phone_data) to stringResource(R.string.mode_up_phone_data_value, name),
                move.stoppedJobs?.let { stringResource(R.string.sandbox_row_running_jobs) to stringResource(R.string.sandbox_jobs_stopped, it) },
            ),
        )
        SandboxInternetNote(move.internet)
        StarterSitesOffer(move.internet, allowedSites, blockedSites, asker)
        MoveUpNotice(move.notice)
    }
}

@Composable
private fun MoveUpNotice(notice: ModeMoveUp.Notice) {
    when (notice) {
        ModeMoveUp.Notice.None -> Unit
        is ModeMoveUp.Notice.RiskRises -> {
            Gap(Dimens.itemGap)
            SheetWarning(stringResource(R.string.mode_up_risk_rises, notice.level.word))
        }
        is ModeMoveUp.Notice.NoSlot -> {
            Gap(Dimens.itemGap)
            Banner(stringResource(toNoSandboxText(notice.code)), icon = Glyphs.warning)
        }
    }
}
