package app.receptor.broker.approval

import app.receptor.uikit.page.Banner
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.Para
import app.receptor.uikit.page.SectionLabel
import app.receptor.uikit.page.Trailing
import androidx.compose.ui.unit.dp
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.Glyphs
import app.receptor.uikit.theme.ReceptorTheme
import androidx.compose.material3.Text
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

internal fun asksOnlyToConnect(offer: SignInOffer?, shared: Set<AbilityId>): Boolean = shared.isEmpty() || offer?.isAllOf(shared) == true

@Composable
internal fun SignInMode(
    features: Features,
    who: String,
    draft: SignInDraft,
    shared: Set<AbilityId>,
    findRefusal: (AgentMode) -> CodeAccess?,
    offer: SignInOffer? = null,
    firstMode: AgentMode = AgentMode.AT_SIGN_IN,
    onChange: (SignInDraft) -> Unit,
) {
    var refusedCode by remember { mutableStateOf<CodeAccess?>(null) }
    var isChangingAccess by rememberSaveable { mutableStateOf(draft.mode != firstMode) }
    val isShort = asksOnlyToConnect(offer, shared)
    val readsOnly = isShort && !isChangingAccess && shared.isNotEmpty() && draft.mode == AgentMode.READ_ONLY
    if (shared.isEmpty()) {
        Para(stringResource(R.string.common_nothing_shared))
    } else {
        val hasAll = shared.none { it in draft.excluded }
        if (!isShort) {
            SectionLabel(
                stringResource(R.string.approval_shared_abilities), top = 0.dp,
                action = stringResource(if (hasAll) R.string.clear_all else R.string.select_all).takeIf { shared.size > 1 },
            ) { onChange(draft.withAbilities(shared, isOn = !hasAll)) }
        }
        SharedAbilityRows(features, shared, offer) { Trailing.Switch(it !in draft.excluded) { isOn -> onChange(draft.withAbility(it, isOn)) } }
    }
    Gap(Dimens.itemGap)
    if (isShort && !isChangingAccess) {
        Group {
            item {
                ListRow(
                    draft.mode.label,
                    below = if (shared.isEmpty()) null else { { Text(if (readsOnly) stringResource(R.string.approval_read_only) else features.toSubtitle(draft.mode), style = ReceptorTheme.type.body) } },
                    trailing = Trailing.Disclosure(isExpanded = false), onClick = { isChangingAccess = true },
                )
            }
        }
    } else {
        ModeRows(isSelected = { it == draft.mode }, onChoose = { chosen ->
            refusedCode = findRefusal(chosen)
            if (refusedCode == null) onChange(draft.copy(mode = chosen))
        })
    }
    Para(
        when {
            shared.isEmpty() -> stringResource(R.string.approval_disconnect_later, who)
            readsOnly -> stringResource(R.string.approval_stop_sharing, who)
            else -> toSharingText(who, draft, shared)
        },
        top = Dimens.itemGap,
    )
    refusedCode?.let { Banner(title = stringResource(toNoSandboxText(it)), modifier = Modifier.padding(top = Dimens.labelGap), icon = Glyphs.warning) }
}

@Composable
private fun toSharingText(who: String, draft: SignInDraft, shared: Set<AbilityId>): String = when {
    shared.all { it in draft.excluded } -> stringResource(R.string.approval_shares_nothing)
    draft.mode.settings.asksEveryStep -> stringResource(R.string.approval_stop_sharing, who)
    else -> stringResource(R.string.approval_reads_without_asking, who) + " " + stringResource(R.string.approval_stop_sharing, who)
}

@Composable
private fun SharedAbilityRows(features: Features, shared: Set<AbilityId>, offer: SignInOffer?, toTrailing: (AbilityId) -> Trailing) {
    Group {
        listSharedAbilities(features, shared).forEach { ability ->
            item {
                val offered = offer?.takeIf { it.ability == ability.id }
                ListRow(
                    stringResource(offered?.title ?: ability.title),
                    icon = ability.icon,
                    below = offered?.details?.takeIf { it.isNotEmpty() }?.let { lines ->
                        { lines.forEach { Text(it.replaceFirstChar(Char::uppercase), style = ReceptorTheme.type.body) } }
                    },
                    trailing = toTrailing(ability.id),
                )
            }
        }
    }
}

internal fun findSignInSandboxRefusal(app: BrokerApp, mode: AgentMode): CodeAccess? =
    (app.sandboxes.getPlan(null, mode.settings.code) as? SandboxPlan.Refuse)?.code
