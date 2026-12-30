package app.receptor.broker.ui.screens.abilities

import app.receptor.uikit.page.DecisionPage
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
import app.receptor.broker.ui.screens.disclosureLines
import app.receptor.broker.ui.screens.disclosureProvider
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
import app.receptor.uikit.sheet.rememberResumeCount
import app.receptor.uikit.theme.Dimens
import receptor.core.abilities.AbilityId
import receptor.core.abilities.GrantKind
import receptor.core.abilities.GrantStep
import receptor.core.abilities.PermissionRequest
import receptor.core.policy.AgentRecord
import receptor.core.policy.ModeText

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
    val canChange = agent.record.settings.canAct
    val step = Abilities.findStepBeforeUse(facts, chosen, canChange)
    val asked = abilities.filter { it.id in chosen }.ifEmpty { abilities }
    val usage = AskedAccess.SCREEN_TIME.takeIf { it.kind == step?.kind }

    fun answer(declined: Set<AbilityId>) {
        app.permissionRequests.saveAnswer(request, declined, agent.connection)
        nav.pop()
    }

    DecisionPage(
        if (step == null) toShareTitle(agent.connection.name, asked, context::getStringWithArgs)
        else toAndroidAccessTitle(asked, canChange, context::getStringWithArgs),
        onUp = { nav.pop() },
        actions = {
            ButtonStack {
                val action = when {
                    step == null -> stringResource(R.string.abilities_request_share, agent.connection.name)
                    usage != null -> stringResource(usage.agree)
                    step.kind == GrantKind.RUNTIME_PERMISSIONS && !actions.isBlocked(step) -> stringResource(R.string.setup_continue)
                    else -> stringResource(GrantStepText.toText(step, actions.isBlocked(step)).button)
                }
                FilledButton(action, {
                    if (step != null) actions.request(step, isDisclosed = disclosureProvider(step.kind) == null) { guided = step.kind }
                    else asker.askToShareWithAgent(chosen, agent.connection) { answer(turnedDown.toSet()) }
                }, Modifier.fillMaxWidth(), enabled = chosen.isNotEmpty())
                OutlinedButton(stringResource(R.string.common_not_now), { answer(request.abilities) }, Modifier.fillMaxWidth())
            }
        },
    ) {
        SectionLabel(stringResource(R.string.abilities_request_says, agent.connection.name), top = 0.dp)
        QuoteBlock(request.words.quoted)
        Gap(Dimens.itemGap)
        if (step == null || abilities.size > 1) {
            RequestedAbilities(abilities, agent, turnedDown) { id, isOn -> turnedDown = if (isOn) turnedDown - id else turnedDown + id }
        }
        when {
            chosen.isEmpty() -> Unit
            step == null -> Para(stringResource(R.string.abilities_request_turn_off, agent.connection.name), quiet = true, top = Dimens.itemGap)
            usage != null -> UsageDisclosure(usage, agent.connection.name)
            step.kind == GrantKind.RUNTIME_PERMISSIONS && !actions.isBlocked(step) && findOnlyRead(asked, canChange) != null ->
                Para(toAccessThenShare(agent.connection.name, asked, context::getStringWithArgs), top = Dimens.labelGap)
            else -> AndroidAccess(step, chosen, actions.isBlocked(step), agent.connection.name)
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
                ListRow(
                    stringResource(ability.title),
                    subtitle = toRequestedUse(ability, agent.record),
                    icon = ability.icon,
                    trailing = if (abilities.size == 1) null else Trailing.Switch(ability.id !in turnedDown) { onChange(ability.id, it) },
                )
            }
        }
    }
}

@Composable
private fun UsageDisclosure(usage: AskedAccess, agent: String) {
    Para(stringResource(usage.disclosure), top = Dimens.itemGap)
    Para(stringResource(usage.how), top = Dimens.labelGap)
    Para(stringResource(R.string.abilities_request_next_line, agent), top = Dimens.labelGap)
}

@Composable
private fun toRequestedUse(ability: Abilities.Ability, record: AgentRecord): String {
    val isReading = !ability.id.needsAgentOptIn && ModeText.toSharedUse(record.settings, ability.id) == ModeText.SharedUse.READS_WITHOUT_ASKING
    if (!isReading) return toSharedUseLine(ability, record)
    return stringResource(R.string.common_agent_line, ModeText.toTitle(record.view), stringResource(R.string.abilities_request_reads))
}

@Composable
private fun AndroidAccess(step: GrantStep, chosen: Set<AbilityId>, isBlocked: Boolean, agent: String) {
    val disclosed = disclosureLines(step, chosen)
    disclosed.forEach { Para(stringResource(it), top = Dimens.labelGap) }
    val text = GrantStepText.toText(step, isBlocked)
    val asksNext = step.kind == GrantKind.RUNTIME_PERMISSIONS && !isBlocked && disclosed.isNotEmpty()
    if (step.kind != GrantKind.ACCESSIBILITY && !asksNext) Para(text.buildLine(LocalContext.current::getStringWithArgs), top = Dimens.labelGap)
    Para(stringResource(R.string.abilities_request_next_line, agent), top = Dimens.labelGap)
}
