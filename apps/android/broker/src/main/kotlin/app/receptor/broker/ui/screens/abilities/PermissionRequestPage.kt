package app.receptor.broker.ui.screens.abilities

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.abilities.GrantFacts
import app.receptor.broker.abilities.GrantStepText
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.ui.Nav
import app.receptor.broker.ui.Page
import app.receptor.broker.ui.getStringWithArgs
import app.receptor.broker.ui.rememberPermissionAsker
import app.receptor.broker.ui.screens.RestrictedAccessGuide
import app.receptor.broker.ui.screens.connect.AskedAccess
import app.receptor.broker.ui.screens.rememberGrantActions
import app.receptor.broker.ui.screens.toSharedUseLine
import app.receptor.uikit.control.ButtonStack
import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.control.OutlinedButton
import app.receptor.uikit.page.EmptyState
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.Para
import app.receptor.uikit.page.QuoteBlock
import app.receptor.uikit.page.SectionLabel
import app.receptor.uikit.page.Trailing
import app.receptor.uikit.sheet.SheetTitle
import app.receptor.uikit.sheet.rememberResumeCount
import app.receptor.uikit.theme.Dimens
import receptor.core.abilities.AbilityId
import receptor.core.abilities.GrantKind
import receptor.core.abilities.GrantStep
import receptor.core.abilities.PermissionRequest

@Composable
internal fun PermissionRequestPage(app: BrokerApp, nav: Nav, requestId: String, tick: Long) {
    val resumed = rememberResumeCount()
    val request = remember(tick, resumed, requestId) { app.permissionRequests.listOpen().find { it.id == requestId } }
    val agents = remember(tick, resumed) { OwnerPermissions.listAgents(app) }
    val agent = agents.find { it.connection.id == request?.connectionId }
    if (request == null || agent == null) {
        Page(stringResource(R.string.common_abilities), nav) { EmptyState(stringResource(R.string.common_request_ended)) }
        return
    }
    val facts = remember(tick, resumed) { Abilities.getGrantFacts(app) }
    OpenPermissionRequest(app, nav, request, agent, facts, hasOtherAgents = agents.size > 1)
}

@Composable
private fun OpenPermissionRequest(app: BrokerApp, nav: Nav, request: PermissionRequest, agent: OwnerPermissions.Agent, facts: GrantFacts, hasOtherAgents: Boolean) {
    val context = LocalContext.current
    val asker = rememberPermissionAsker(app)
    val actions = rememberGrantActions(app)
    var guided by rememberSaveable { mutableStateOf<GrantKind?>(null) }
    var turnedDown by rememberSaveable(request.id) { mutableStateOf(emptyList<AbilityId>()) }
    val abilities = request.abilities.mapNotNull { Abilities.find(it, facts.features) }
    val chosen = request.abilities - turnedDown.toSet()
    val step = Abilities.findStepBeforeUse(facts, chosen)
    val usage = AskedAccess.SCREEN_TIME.takeIf { it.kind == step?.kind }

    fun answer(declined: Set<AbilityId>) {
        app.permissionRequests.saveAnswer(request, declined, agent.connection)
        nav.pop()
    }

    Page(
        stringResource(R.string.common_receptor), nav,
        buttons = {
            ButtonStack {
                val action = when {
                    step == null -> stringResource(R.string.abilities_request_share, agent.connection.name)
                    usage != null -> stringResource(usage.agree)
                    else -> stringResource(GrantStepText.toText(step, actions.isBlocked(step)).button)
                }
                FilledButton(action, {
                    if (step != null) actions.request(step, isDisclosed = usage != null) { guided = step.kind }
                    else asker.askToShareWithAgent(chosen, agent.connection) { answer(turnedDown.toSet()) }
                }, Modifier.fillMaxWidth(), enabled = chosen.isNotEmpty())
                OutlinedButton(stringResource(R.string.common_not_now), { answer(request.abilities) }, Modifier.fillMaxWidth())
            }
        },
    ) {
        SheetTitle(toRequestTitle(agent.connection.name, abilities, context::getStringWithArgs))
        Gap(Dimens.inset)
        SectionLabel(stringResource(R.string.abilities_request_says, agent.connection.name), top = 0.dp)
        QuoteBlock(request.words.quoted)
        Gap(Dimens.itemGap)
        RequestedAbilities(abilities, agent, turnedDown) { id, isOn -> turnedDown = if (isOn) turnedDown - id else turnedDown + id }
        when {
            chosen.isEmpty() -> Unit
            step == null -> Para(stringResource(R.string.abilities_request_ready, agent.connection.name), top = Dimens.itemGap)
            usage != null -> UsageDisclosure(usage, agent.connection.name)
            else -> StepLine(step, actions.isBlocked(step))
        }
        if (hasOtherAgents) Para(stringResource(R.string.abilities_request_other_agents), quiet = true, top = Dimens.itemGap)
    }
    guided?.let { kind -> RestrictedAccessGuide(kind, facts, actions, isDisclosed = kind == usage?.kind) { guided = null } }
}

@Composable
private fun RequestedAbilities(abilities: List<Abilities.Ability>, agent: OwnerPermissions.Agent, turnedDown: List<AbilityId>, onChange: (AbilityId, Boolean) -> Unit) {
    Group {
        abilities.forEach { ability ->
            item {
                val shares = stringResource(ability.shares).replaceFirstChar(Char::uppercase)
                ListRow(
                    stringResource(ability.title),
                    subtitle = shares + "\n" + toSharedUseLine(ability, agent.record),
                    icon = ability.icon,
                    trailing = if (abilities.size == 1) null else Trailing.Switch(ability.id !in turnedDown) { onChange(ability.id, it) },
                )
            }
        }
    }
}

@Composable
private fun UsageDisclosure(usage: AskedAccess, agent: String) {
    usage.disclosure.forEach { Para(stringResource(it), top = Dimens.itemGap) }
    Para(stringResource(R.string.setup_share_next, agent), top = Dimens.labelGap)
    Para(stringResource(usage.how), top = Dimens.labelGap)
}

@Composable
private fun StepLine(step: GrantStep, isBlocked: Boolean) {
    val text = GrantStepText.toText(step, isBlocked)
    if (step.kind != GrantKind.ACCESSIBILITY) Para(text.buildLine(LocalContext.current::getStringWithArgs), quiet = true, top = Dimens.itemGap)
}
