package app.receptor.broker.ui.screens

import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.Trailing
import app.receptor.uikit.sheet.ConfirmSheet
import app.receptor.uikit.sheet.SheetAction
import app.receptor.uikit.sheet.SheetLead
import app.receptor.uikit.theme.Dimens
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.BrokerApp
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.R
import app.receptor.broker.ui.*
import app.receptor.broker.ui.screens.agent.toCannotActLine
import receptor.core.abilities.AbilityId
import receptor.core.policy.AgentRecord
import receptor.core.policy.ModeText

internal class PhoneAbilitySwitches(private val openShare: (AbilityId, String?) -> Unit, private val turnOff: (AbilityId) -> Unit) {
    fun change(id: AbilityId, isOn: Boolean) = if (isOn) openShare(id, null) else turnOff(id)

    fun askToShareWith(id: AbilityId, connectionId: String) = openShare(id, connectionId)
}

@Composable
internal fun rememberPhoneAbilitySwitches(
    app: BrokerApp,
    agents: List<OwnerPermissions.Agent>,
    actions: GrantActions? = null,
    asker: PermissionAsker = rememberPermissionAsker(app),
    guide: ((AbilityId) -> Unit)? = null,
): PhoneAbilitySwitches {
    var sharing by rememberSaveable { mutableStateOf<AbilityId?>(null) }
    var openedFor by rememberSaveable { mutableStateOf<String?>(null) }
    var nextGrant by rememberSaveable { mutableStateOf<AbilityId?>(null) }
    LaunchedEffect(nextGrant) {
        val id = nextGrant ?: return@LaunchedEffect
        nextGrant = null
        if (!app.prefs.isAbilityOn(id)) return@LaunchedEffect
        val step = Abilities.findNextGrant(Abilities.getGrantFacts(app), id).findStepForSwitch() ?: return@LaunchedEffect
        actions?.request(step, guide = guide?.let { openGuide -> { openGuide(id) } })
    }
    sharing?.let { id ->
        Abilities.find(id, app.features)?.let { ability ->
            ShareAbilitySheet(ability, agents, openedFor, { app.prefs.isAgentAbilityOn(it, id) }, onDismiss = { sharing = null }) { choices ->
                sharing = null
                asker.askToShareAbility(id, choices) {
                    if (actions != null) nextGrant = id
                }
            }
        }
    }
    return PhoneAbilitySwitches(
        openShare = { id, connectionId ->
            openedFor = connectionId
            sharing = id
        },
        turnOff = asker::turnPhoneAbilityOff,
    )
}

@Composable
internal fun ShareAbilitySheet(
    ability: Abilities.Ability,
    agents: List<OwnerPermissions.Agent>,
    openedFor: String?,
    isAgentOn: (String) -> Boolean,
    onDismiss: () -> Unit,
    onConfirm: (Map<String, Boolean>) -> Unit,
) {
    var ownerChoices by rememberSaveable(ability.id, openedFor) { mutableStateOf(HashMap(buildStartingChoices(openedFor))) }
    val choices = remember(agents, ownerChoices) { buildShareChoices(agents.map { it.connection.id }, ownerChoices, isAgentOn) }
    val title = stringResource(ability.title)
    val action = SheetAction(stringResource(R.string.abilities_share_confirm), SheetAction.Kind.FINGERPRINT) {
        onConfirm(choices)
    }
    ConfirmSheet(stringResource(R.string.abilities_share_title, title), action, onDismiss, hasOwnScroll = true) {
        SheetLead(stringResource(R.string.abilities_share_line, stringResource(ability.shares)))
        if (agents.isNotEmpty()) {
            Gap(Dimens.inset)
            Group(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                agents.forEach { (connection, record) ->
                    item {
                        ListRow(
                            connection.name,
                            subtitle = toSharedUseLine(ability, record),
                            singleLineSubtitle = true,
                            trailing = Trailing.Switch(choices.getValue(connection.id)) { isOn ->
                                ownerChoices = HashMap(ownerChoices + (connection.id to isOn))
                            },
                        )
                    }
                }
            }
        }
        if (agents.isEmpty()) SheetLead(stringResource(if (ability.id.needsAgentOptIn) R.string.agent_messages_no_agents else R.string.abilities_share_no_agents))
    }
}

@Composable
internal fun toSharedUseLine(ability: Abilities.Ability, record: AgentRecord): String {
    toCannotActLine(ability, record.settings)?.let { return it }
    val mode = ModeText.toTitle(record.view)
    if (ability.id.needsAgentOptIn) return mode
    val use = when (ModeText.toSharedUse(record.settings, ability.id)) {
        ModeText.SharedUse.ASKS_EACH_TIME -> R.string.abilities_share_asks_each_time
        ModeText.SharedUse.READS_WITHOUT_ASKING -> R.string.abilities_share_reads_without_asking
        ModeText.SharedUse.ACTS_WITHOUT_ASKING -> R.string.abilities_share_acts_without_asking
    }
    return stringResource(R.string.common_agent_line, mode, stringResource(use))
}

internal fun buildStartingChoices(openedFor: String?): Map<String, Boolean> = listOfNotNull(openedFor).associateWith { true }

internal fun buildShareChoices(
    agentIds: List<String>,
    ownerChoices: Map<String, Boolean>,
    isAgentOn: (String) -> Boolean,
): Map<String, Boolean> = agentIds.associateWith { ownerChoices[it] ?: isAgentOn(it) }
