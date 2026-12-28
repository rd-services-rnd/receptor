package app.receptor.broker.ui.screens.module

import app.receptor.broker.modules.ModuleRow
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import app.receptor.broker.R
import app.receptor.broker.modules.InstalledModule
import app.receptor.broker.modules.ModuleApproval
import app.receptor.broker.modules.ModuleCandidate
import app.receptor.uikit.page.Banner
import app.receptor.uikit.page.BannerTone
import app.receptor.uikit.page.FactList
import app.receptor.uikit.page.Para
import app.receptor.uikit.page.SectionLabel
import app.receptor.uikit.theme.Dimens
import receptor.core.modules.ModuleChange
import receptor.core.modules.ModuleDeclaration
import receptor.core.modules.ModuleDeclarationLimits
import receptor.core.modules.ModuleInterface
import receptor.core.modules.ModuleQuote
import receptor.core.modules.ModuleStatus

internal data class ModuleActionPlan(@param:StringRes val labelRes: Int, @param:StringRes val promptRes: Int, val isEnabled: Boolean)

internal fun planModuleAction(
    row: ModuleRow,
    review: ModuleApproval?,
    installed: List<InstalledModule>,
    contested: Map<ModuleInterface, ModuleCandidate>,
    hasRefusal: Boolean,
    hasPicks: Boolean,
): ModuleActionPlan? {
    if (review == null || hasRefusal) return null
    val byPackage = installed.associateBy { it.candidate.packageName }
    val members = review.members.mapNotNull { byPackage[it.packageName] }
    val hasPendingMember = members.any { it.status != ModuleStatus.On }
    if (!hasPendingMember && contested.isEmpty()) return null
    val isEnabled = hasPendingMember || hasPicks
    return when {
        !hasPendingMember -> ModuleActionPlan(R.string.modules_use, R.string.modules_use_ask, isEnabled)
        row.primary.status == ModuleStatus.Blocked -> ModuleActionPlan(R.string.modules_approve_app, R.string.modules_approve_app_ask, isEnabled)
        row.primary.status == ModuleStatus.On -> ModuleActionPlan(R.string.modules_approve_sandbox, R.string.modules_approve_sandbox_ask, isEnabled)
        row.primary.isApproved || members.any { it.status is ModuleStatus.NeedsReapproval } ->
            ModuleActionPlan(R.string.modules_approve_changes, R.string.modules_approve_changes_ask, isEnabled)
        else -> ModuleActionPlan(R.string.common_turn_on, R.string.modules_turn_on_ask, isEnabled)
    }
}

@Composable
internal fun ModuleStatusBanner(module: InstalledModule) {
    val spacing = Modifier.padding(top = Dimens.labelGap)
    when (val status = module.status) {
        ModuleStatus.Blocked -> Banner(
            stringResource(R.string.modules_certificate_changed), spacing,
            text = stringResource(R.string.modules_certificate_changed_line), tone = BannerTone.Danger,
        )
        is ModuleStatus.Invalid -> Banner(stringResource(R.string.modules_invalid_sheet), spacing, tone = BannerTone.Danger)
        is ModuleStatus.NeedsReapproval -> Banner(
            stringResource(R.string.modules_changes_title), spacing,
            text = when {
                module.serving.isEmpty() -> stringResource(R.string.modules_off_until_approved)
                status.change.hasOnlyChangedText -> stringResource(R.string.modules_text_changed)
                else -> null
            },
        )
        else -> Unit
    }
}

@Composable
internal fun ModuleChanges(change: ModuleChange, declaration: ModuleDeclaration?) {
    val lines = buildList {
        addAll(toAccessLines(summariseAndroidAccess(change.newPermissions, change.addsInternet, usesAccessibility = false)))
        declaration?.let(change::listNewAbilities).orEmpty().forEach { add(toModuleText(it.title, ModuleDeclarationLimits.MAX_TITLE_CODE_POINTS)) }
        change.newRequirements.sortedBy { it.key }.forEach { add(stringResource(R.string.modules_now_needs, toRequirementName(it))) }
        joinOwnerNames(change.newInterfaces).takeIf { it.isNotEmpty() }?.let { add(stringResource(R.string.modules_now_offers, it)) }
        if (change.hasChangedId) add(stringResource(R.string.modules_identity_changed))
        if (change.hasChangedSlot) add(stringResource(R.string.modules_slot_changed))
    }
    if (lines.isEmpty()) return
    SectionLabel(stringResource(R.string.modules_new_in_update))
    FactList(lines.map(::AnnotatedString))
}

@Composable
internal fun ModuleOffer(candidate: ModuleCandidate) {
    val access = toAccessLines(remember(candidate) { summariseAndroidAccess(candidate.pkg) })
    if (access.isNotEmpty()) {
        SectionLabel(stringResource(R.string.modules_android_access))
        FactList(access.map(::AnnotatedString))
    }
    Para(stringResource(R.string.modules_choose_later), top = Dimens.inset)
}

@Composable
internal fun SeparateAppNote() = Para(stringResource(R.string.modules_android_and_activity), quiet = true, top = Dimens.inset)

internal fun toModuleText(text: String, maxCodePoints: Int): String = ModuleQuote.singleLine(text, maxCodePoints)

@Composable
private fun toAccessLines(summary: AndroidAccessSummary): List<String> {
    val packages = LocalContext.current.packageManager
    val others = remember(summary.others) { packages.listOwnerGrantedLabels(summary.others) }
    return summary.lines.map { stringResource(it.text) } + others
}
