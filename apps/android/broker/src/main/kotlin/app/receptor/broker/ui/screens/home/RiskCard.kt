package app.receptor.broker.ui.screens.home

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.receptor.broker.BrokerApp
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.R
import app.receptor.broker.risk.Risks
import app.receptor.broker.ui.rememberSavedPins
import app.receptor.uikit.page.Banner
import app.receptor.uikit.page.BannerAction
import app.receptor.uikit.page.BannerActions
import app.receptor.uikit.page.BannerTone
import app.receptor.uikit.page.Card
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.Glyphs
import app.receptor.broker.ui.Nav
import app.receptor.broker.ui.PermissionAsker
import app.receptor.uikit.theme.ReceptorTheme
import app.receptor.broker.ui.Route
import app.receptor.broker.ui.date
import app.receptor.broker.ui.getStringWithArgs
import app.receptor.uikit.sheet.rememberResumeCount
import receptor.core.policy.AgentMode
import receptor.core.policy.AgentSettings
import receptor.core.policy.ModeText
import receptor.core.policy.RiskLevel
import receptor.core.policy.RiskSummary
import receptor.core.notifications.WideAccess

internal enum class RiskCardAction { BACK_TO_BRAKE, REVIEW_RISKY_ABILITIES, REVIEW_APPS }

private const val MOST_ACTIONS_SHOWN = 2

internal data class RiskCardContent(val title: String, val details: String, val isHigh: Boolean, val actions: List<RiskCardAction>) {
    companion object {
        fun find(reasons: List<Pair<String, RiskLevel>>, agents: List<AgentSettings>, hasRiskyAppListItems: Boolean, hasRiskySwitchOn: Boolean, wideAccessLine: String? = null): RiskCardContent? {
            val actions = listOfNotNull(
                RiskCardAction.BACK_TO_BRAKE.takeIf { agents.any { it.isWiderSomewhereThan(AgentMode.BRAKE.settings) } },
                RiskCardAction.REVIEW_RISKY_ABILITIES.takeIf { hasRiskySwitchOn },
                RiskCardAction.REVIEW_APPS.takeIf { hasRiskyAppListItems },
            ).take(MOST_ACTIONS_SHOWN)
            if (reasons.isEmpty() && actions.isEmpty()) return null
            val level = RiskSummary.level(reasons)
            val details = ModeText.listRiskDetails(reasons, anyAgentActsWithoutAsking = agents.any { it.canAct && !it.asksEveryStep })
            return RiskCardContent(ModeText.toRiskTitle(level), (details.take(1) + listOfNotNull(wideAccessLine) + details.drop(1)).joinToString("\n"), level >= RiskLevel.HIGH, actions)
        }
    }
}

internal fun findWideAccessLine(
    agents: List<OwnerPermissions.Agent>,
    findWideAccess: (String) -> WideAccess?,
    getText: (Int, List<Any>) -> String,
): String? {
    val (agent, sinceMs) = agents.filter { it.record.settings.sendsUnaskedAfterReading }
        .mapNotNull { agent -> findWideAccess(agent.connection.id)?.sinceMs?.let { agent to it } }
        .minByOrNull { it.second } ?: return null
    return getText(R.string.risk_wide_access_since, listOf(agent.connection.name, ModeText.toAccessName(agent.record.settings), date(sinceMs)))
}

@Composable
internal fun rememberRiskContent(app: BrokerApp, tick: Long): RiskCardContent? {
    val context = LocalContext.current
    val resumed = rememberResumeCount()
    val pins = rememberSavedPins(app, tick, resumed) ?: return null
    return remember(tick, resumed, pins) {
        val agents = OwnerPermissions.listAgents(app)
        val hasRiskyAppListItems = pins.listAppPackages().isNotEmpty()
        val hasRiskySwitchOn = Risks.listOffered(app).any { Risks.isSwitchedOn(app, it) }
        RiskCardContent.find(Risks.listReasons(app, pins), agents.map { it.record.settings }, hasRiskyAppListItems, hasRiskySwitchOn, findWideAccessLine(agents, app.prefs::findWideAccess, context::getStringWithArgs))
    }
}

@Composable
internal fun RiskCard(content: RiskCardContent, nav: Nav, asker: PermissionAsker) {
    val context = LocalContext.current
    val brake = AgentMode.BRAKE
    val actions = content.actions.map { action ->
        when (action) {
            RiskCardAction.BACK_TO_BRAKE -> BannerAction(context.getString(R.string.mode_back_to, brake.label)) { asker.narrowEveryAgent(brake) }
            RiskCardAction.REVIEW_RISKY_ABILITIES -> BannerAction(context.getString(R.string.risk_review_abilities)) { nav.push(Route.NeverAllowed) }
            RiskCardAction.REVIEW_APPS -> BannerAction(context.getString(R.string.risk_review_apps)) { nav.push(Route.HiddenApps) }
        }
    }
    if (content.isHigh) {
        Banner(content.title, text = content.details, tone = BannerTone.Ask, icon = Glyphs.warning, actions = actions)
        return
    }
    val c = ReceptorTheme.colors
    Card {
        Text(content.title, style = ReceptorTheme.type.bodyMedium, color = c.text)
        if (content.details.isNotEmpty()) Text(content.details, style = ReceptorTheme.type.small, color = c.text2)
        BannerActions(actions, Modifier.padding(top = Dimens.labelGap))
    }
}
