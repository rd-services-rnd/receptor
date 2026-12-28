package app.receptor.broker.ui.screens.activity

import app.receptor.broker.approval.openRequest
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import app.receptor.broker.activity.ActivityFeed.Line
import app.receptor.broker.activity.ActivityFeed.Refusal
import app.receptor.broker.BrokerApp
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.R
import app.receptor.broker.ui.Nav
import app.receptor.broker.ui.PermissionAsker
import app.receptor.broker.ui.Route
import app.receptor.broker.ui.getStringWithArgs
import app.receptor.uikit.sheet.rememberResumeCount
import receptor.core.abilities.AbilityId
import receptor.core.activity.Fix
import receptor.core.activity.findFix
import receptor.core.activity.findSiteFix
import receptor.core.net.SitePattern
import receptor.core.policy.AgentAbilityChange
import app.receptor.broker.ui.screens.rememberGrantActions
import app.receptor.broker.ui.screens.rememberPhoneAbilitySwitches

internal class FixActions(
    private val openRequest: (String) -> Unit,
    private val askToTurnOnPhoneAbility: (AbilityId) -> Unit,
    private val askToTurnOnAgentAbility: (AbilityId, String) -> Unit,
    private val pushAndroidAccess: (AbilityId) -> Unit,
    private val push: (Route) -> Unit,
    private val askToAllowSite: (SitePattern) -> Unit,
) {
    fun toAction(fix: Fix, getText: (Int, List<Any>) -> String): Pair<String, () -> Unit> = when (fix) {
        is Fix.Review -> getText(R.string.common_review, emptyList()) to { openRequest(fix.requestId) }
        is Fix.TurnOnPhoneAbility -> getText(R.string.common_turn_on, emptyList()) to { askToTurnOnPhoneAbility(fix.ability) }
        is Fix.TurnOnAgentAbility -> getText(R.string.common_turn_on, emptyList()) to { askToTurnOnAgentAbility(fix.ability, fix.connectionId) }
        is Fix.AllowAndroidAccess -> getText(R.string.common_fix_allow_android_access, emptyList()) to { pushAndroidAccess(fix.ability) }
        is Fix.ChangeMode -> getText(R.string.common_fix_change_mode, emptyList()) to { push(Route.Mode(fix.connectionId)) }
        Fix.AddToPeople -> getText(R.string.common_open_people, emptyList()) to { push(Route.People) }
        is Fix.AllowSite -> getText(R.string.common_allow_site, listOf(fix.pattern.canonical)) to { askToAllowSite(fix.pattern) }
    }
}

@Composable
internal fun rememberFixActions(app: BrokerApp, nav: Nav, asker: PermissionAsker, tick: Long): FixActions {
    val context = LocalContext.current
    val resumed = rememberResumeCount()
    val agents = remember(tick, resumed) { OwnerPermissions.listAgents(app) }
    val phoneSwitches by rememberUpdatedState(
        rememberPhoneAbilitySwitches(app, agents, rememberGrantActions(app), asker, guide = nav::pushAndroidAccess),
    )
    return remember(app, nav, asker, context) {
        FixActions(
            openRequest = { openRequest(context, it) },
            askToTurnOnPhoneAbility = { phoneSwitches.change(it, true) },
            askToTurnOnAgentAbility = { ability, connectionId ->
                app.auth.connection(connectionId)?.let { agent -> asker.askAgentAbility(connectionId, agent.name, AgentAbilityChange(ability, true)) }
            },
            pushAndroidAccess = nav::pushAndroidAccess,
            push = nav::push,
            askToAllowSite = { asker.askAllowSite(it) },
        )
    }
}

internal fun findLineFix(app: BrokerApp, line: Line): Fix? = findFix(
    line.pendingRequestId, (line.refusal as? Refusal.Known)?.reason, line.actor, line.ability?.id,
    line.blockingAbilitySwitch, app.prefs::isAbilityOn,
    findAgentAbilityOn = { actor, ability ->
        OwnerPermissions.findAgent(app, actor)?.let { app.prefs.isAgentAbilityOn(actor, ability) }
    },
    findAgentCanAct = { actor -> OwnerPermissions.findAgent(app, actor)?.settings?.canAct },
) ?: findSiteFix(line.blockedSite, line.blockedSiteReason, app.prefs.allowedSites())

internal fun feedActionFor(app: BrokerApp, fixes: FixActions, context: Context, line: Line): Pair<String, () -> Unit>? =
    findLineFix(app, line)?.let { fixes.toAction(it, context::getStringWithArgs) }
        ?: line.undoId?.let { id -> context.getString(R.string.activity_undo) to { undoHealthChangeWithoutFingerprintBecauseUndoOnlyNarrows(app, context, id) } }
