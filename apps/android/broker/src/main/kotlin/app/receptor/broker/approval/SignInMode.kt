package app.receptor.broker.approval

import app.receptor.uikit.control.QuietButton
import app.receptor.uikit.control.QuietEdge
import app.receptor.uikit.page.Banner
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.Para
import app.receptor.uikit.page.SectionLabel
import app.receptor.uikit.page.Trailing
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.Glyphs
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.ui.*
import app.receptor.broker.ui.screens.listSharedAbilities
import receptor.core.abilities.AbilityId
import receptor.core.features.Features
import receptor.core.policy.AgentMode
import receptor.core.policy.CodeAccess
import receptor.core.sandbox.SandboxPlan

@Composable
internal fun SignInMode(
    features: Features,
    draft: SignInDraft,
    shared: Set<AbilityId>,
    findRefusal: (AgentMode) -> CodeAccess?,
    offer: SignInOffer? = null,
    onChange: (SignInDraft) -> Unit,
) {
    var refusedCode by remember { mutableStateOf<CodeAccess?>(null) }
    var isChangingAccess by rememberSaveable { mutableStateOf(draft.mode != AgentMode.AT_SIGN_IN) }
    if (offer != null && offer.isAllOf(shared) && !isChangingAccess) {
        SharedAbilities(features, draft, shared, offer, onChange)
        Gap(Dimens.itemGap)
        Group { item { ListRow(draft.mode.label, subtitle = features.toSubtitle(draft.mode)) } }
        QuietButton(stringResource(R.string.approval_change_access), { isChangingAccess = true }, edge = QuietEdge.START)
        Para(stringResource(R.string.approval_rest_off))
        return
    }
    ModeRows(isSelected = { it == draft.mode }, onChoose = { chosen ->
        refusedCode = findRefusal(chosen)
        if (refusedCode == null) onChange(draft.copy(mode = chosen))
    })
    refusedCode?.let { Banner(title = stringResource(toNoSandboxText(it)), modifier = Modifier.padding(top = Dimens.labelGap), icon = Glyphs.warning) }
    val hasAll = shared.none { it in draft.excluded }
    SectionLabel(
        stringResource(R.string.approval_shared_abilities),
        action = stringResource(if (hasAll) R.string.clear_all else R.string.select_all).takeIf { shared.isNotEmpty() },
    ) { onChange(draft.withAbilities(shared, isOn = !hasAll)) }
    SharedAbilities(features, draft, shared, offer, onChange)
}

@Composable
private fun SharedAbilities(features: Features, draft: SignInDraft, shared: Set<AbilityId>, offer: SignInOffer?, onChange: (SignInDraft) -> Unit) {
    Group {
        if (shared.isEmpty()) item { ListRow(stringResource(R.string.approval_shared_none)) }
        listSharedAbilities(features, shared).forEach { ability ->
            item {
                val details = offer?.takeIf { it.ability == ability.id }?.details.orEmpty()
                ListRow(
                    stringResource(ability.title),
                    subtitle = details.joinToString(", ").replaceFirstChar(Char::uppercase).ifEmpty { null },
                    icon = ability.icon,
                    trailing = Trailing.Switch(ability.id !in draft.excluded) { onChange(draft.withAbility(ability.id, it)) },
                )
            }
        }
    }
}

internal fun findSignInSandboxRefusal(app: BrokerApp, mode: AgentMode): CodeAccess? =
    (app.sandboxes.getPlan(null, mode.settings.code) as? SandboxPlan.Refuse)?.code
