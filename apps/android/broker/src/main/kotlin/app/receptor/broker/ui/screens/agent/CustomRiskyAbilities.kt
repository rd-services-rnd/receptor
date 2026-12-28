package app.receptor.broker.ui.screens.agent

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.risk.Risks
import app.receptor.broker.ui.PermissionAsker
import app.receptor.broker.ui.getStringWithArgs
import app.receptor.broker.ui.screens.abilities.listRiskTitles
import app.receptor.broker.ui.screens.abilities.rememberRiskTurnOn
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.SectionLabel
import app.receptor.uikit.page.Trailing
import receptor.core.policy.AgentChange
import receptor.core.policy.RiskyAbilityId

internal fun toRiskyAbilityLine(ability: RiskyAbilityId, isOnForPhone: Boolean, getText: (Int, List<Any>) -> String): String? = listOfNotNull(
    R.string.custom_risky_camera.takeIf { ability == RiskyAbilityId.CAMERA },
    R.string.abilities_off_on_this_phone.takeIf { !isOnForPhone },
).joinToString(LINE_SEPARATOR) { getText(it, emptyList()) }.ifEmpty { null }

@Composable
internal fun CustomRiskyAbilities(app: BrokerApp, agent: OwnerPermissions.Agent, asker: PermissionAsker, tick: Long, ask: (AgentChange) -> Unit) {
    if (!app.features.canAgentsUseRiskyAbilities) return
    val context = LocalContext.current
    val turnOnForPhone = rememberRiskTurnOn(app, asker, tick)
    val offered = remember(tick) { Risks.listOffered(app).map { it to Risks.isSwitchedOn(app, it) } }
    val moduleTitles = remember(tick) { app.modules.listInstalled().map { it.listRiskTitles() }.fold(emptyMap<RiskyAbilityId, String>()) { all, titles -> all + titles } }
    SectionLabel(stringResource(R.string.abilities_risky))
    Group {
        offered.forEach { (risk, isOnForPhone) ->
            item {
                val isGivenButOff = !isOnForPhone && risk.ability in agent.record.settings.riskyAbilities
                ListRow(
                    moduleTitles[risk.ability] ?: risk.title,
                    subtitle = toRiskyAbilityLine(risk.ability, isOnForPhone, context::getStringWithArgs),
                    trailing = Trailing.Switch(risk.ability in agent.record.settings.riskyAbilities) { isGiven ->
                        if (isGiven && !isOnForPhone) turnOnForPhone(risk.ability, agent) else ask(AgentChange.SetRiskyAbility(risk.ability, isGiven))
                    },
                    onClick = if (isGivenButOff) ({ turnOnForPhone(risk.ability, agent) }) else null,
                )
            }
        }
    }
}

private const val LINE_SEPARATOR = " · "
