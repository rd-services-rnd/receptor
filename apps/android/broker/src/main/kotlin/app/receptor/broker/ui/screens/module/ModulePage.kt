package app.receptor.broker.ui.screens.module

import app.receptor.broker.modules.ModuleRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import app.receptor.broker.R
import app.receptor.broker.modules.InstalledModule
import app.receptor.broker.modules.ModuleApproval
import app.receptor.broker.modules.ModuleCandidate
import app.receptor.broker.ui.AppIcon
import app.receptor.broker.ui.rememberFingerprint
import app.receptor.uikit.control.DestructiveButton
import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.page.Card
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Page
import app.receptor.uikit.page.RadioGroup
import app.receptor.uikit.page.RadioRow
import app.receptor.uikit.page.SectionLabel
import app.receptor.uikit.page.toWrappingName
import app.receptor.uikit.sheet.ConfirmDialog
import app.receptor.uikit.sheet.SheetAction
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.Glyphs
import app.receptor.uikit.theme.ReceptorTheme
import receptor.core.modules.ModuleDeclarationLimits
import receptor.core.modules.ModuleInterface
import receptor.core.modules.ModuleStatus
import receptor.core.modules.ModuleTurnOnRefusal

internal data class ModulePageState(
    val row: ModuleRow,
    val installed: List<InstalledModule>,
    val review: ModuleApproval?,
    val contested: Map<ModuleInterface, ModuleCandidate> = emptyMap(),
    val dependents: List<ModuleCandidate> = emptyList(),
)

internal class ModulePageActions(
    val onUp: () -> Unit,
    val findRefusal: (Map<ModuleInterface, String>) -> ModuleTurnOnRefusal?,
    val approve: (Map<ModuleInterface, String>) -> Unit,
    val turnOff: () -> Unit,
    val openAppInfo: () -> Unit,
    val openModule: (String) -> Unit,
)

@Composable
internal fun ModulePage(state: ModulePageState, actions: ModulePageActions, controls: @Composable () -> Unit) {
    val row = state.row
    val review = state.review
    val fingerprint = rememberFingerprint()
    var picks by remember(review) { mutableStateOf(emptyMap<ModuleInterface, String>()) }
    var isTurningOff by rememberSaveable { mutableStateOf(false) }
    val members = review?.members ?: row.members.map { it.candidate }
    val byPackage = remember(state.installed) { state.installed.associateBy { it.candidate.packageName } }
    val needsReview = members.any { byPackage[it.packageName]?.status != ModuleStatus.On } || state.contested.isNotEmpty()
    val refusal = if (review != null && needsReview) actions.findRefusal(picks) else null
    val plan = planModuleAction(row, review, state.installed, state.contested, refusal != null, picks.isNotEmpty())
    val label = row.label
    FilterCoveredTouches()
    Page(label, actions.onUp, buttons = plan?.let {
        {
            val prompt = stringResource(it.promptRes, label)
            FilledButton(
                stringResource(it.labelRes), { fingerprint.ask(prompt) { actions.approve(picks) } },
                Modifier.fillMaxWidth(), icon = Glyphs.fingerprint, enabled = it.isEnabled,
            )
        }
    }) {
        ModuleStatusBanner(row.primary)
        Gap(Dimens.inset)
        ModuleIntro(row.primary.candidate)
        if (row.isOn) controls()
        else {
            val status = row.primary.status
            if (status is ModuleStatus.NeedsReapproval) ModuleChanges(status.change, row.primary.candidate.parsed)
            ModuleNeeds(row.primary.candidate, state.installed, actions.openModule)
            if (status == ModuleStatus.Off || status == ModuleStatus.Blocked) ModuleOffer(row.primary.candidate)
        }
        refusal?.let { ModuleTurnOnRefusalBanners(it) }
        review?.let { ProviderChoices(it, state.contested, picks) { next -> picks = next } }
        Gap()
        ModuleAppDetails(row.primary, onOpenAppInfo = actions.openAppInfo)
        SeparateAppNote()
        if (row.members.any { it.isApproved }) {
            Gap()
            DestructiveButton(stringResource(R.string.modules_turn_off), { isTurningOff = true }, Modifier.fillMaxWidth())
        }
    }
    if (isTurningOff) TurnOffDialog(state, actions.turnOff) { isTurningOff = false }
}

@Composable
private fun ModuleIntro(candidate: ModuleCandidate) {
    val words = candidate.parsed?.abilities?.values?.sortedBy { it.id }
        ?.map { toModuleText(it.description, ModuleDeclarationLimits.MAX_DESCRIPTION_CODE_POINTS) }.orEmpty()
    if (words.isEmpty()) return
    Card {
        Row(horizontalArrangement = Arrangement.spacedBy(Dimens.inset), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(candidate.packageName, Dimens.touch)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Dimens.unit)) {
                words.forEach { Text(it, style = ReceptorTheme.type.body, color = ReceptorTheme.colors.text) }
            }
        }
    }
}

@Composable
private fun ProviderChoices(
    review: ModuleApproval,
    contested: Map<ModuleInterface, ModuleCandidate>,
    picks: Map<ModuleInterface, String>,
    onPick: (Map<ModuleInterface, String>) -> Unit,
) = contested.forEach { (key, current) ->
    val packageName = review.offers.first { key in it.interfaces }.packageName
    val joining = review.members.first { it.packageName == packageName }
    val isJoining = picks[key] == packageName
    SectionLabel(stringResource(R.string.modules_choose_provider, joinOwnerNames(listOf(key))))
    RadioGroup {
        item { RadioRow(current.pkg.label, !isJoining, { onPick(picks - key) }, subtitle = toWrappingName(current.packageName)) }
        item { RadioRow(joining.pkg.label, isJoining, { onPick(picks + (key to packageName)) }, subtitle = toWrappingName(packageName)) }
    }
}

@Composable
private fun TurnOffDialog(state: ModulePageState, turnOff: () -> Unit, onDismiss: () -> Unit) {
    val names = state.dependents.joinToString(", ") { it.pkg.label }
    ConfirmDialog(
        stringResource(R.string.modules_turn_off_ask, state.row.label),
        if (names.isEmpty()) stringResource(R.string.modules_turn_off_line) else stringResource(R.string.modules_also_turns_off, names),
        SheetAction(stringResource(R.string.modules_turn_off), SheetAction.Kind.DESTRUCTIVE, turnOff),
        onDismiss,
    )
}

@Composable
private fun FilterCoveredTouches() {
    val view = LocalView.current
    DisposableEffect(view) {
        val previous = view.filterTouchesWhenObscured
        view.filterTouchesWhenObscured = true
        onDispose { view.filterTouchesWhenObscured = previous }
    }
}
