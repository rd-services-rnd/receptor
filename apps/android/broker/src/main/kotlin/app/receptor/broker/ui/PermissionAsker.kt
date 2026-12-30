package app.receptor.broker.ui

import app.receptor.uikit.fingerprint.Fingerprint
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.abilities.AbilitySwitches
import app.receptor.broker.BrokerApp
import app.receptor.broker.agents.OwnerConfirmation
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.R
import app.receptor.broker.risk.Risks
import app.receptor.broker.ui.screens.agent.StarterSitesToAllow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import receptor.core.abilities.AbilityId
import receptor.core.auth.Connection
import receptor.core.net.SitePattern
import receptor.core.policy.AgentAbilityChange
import receptor.core.policy.AgentChange
import receptor.core.policy.AgentMode
import receptor.core.policy.AgentPlan
import receptor.core.policy.CodeAccess
import receptor.core.policy.InternetAccess
import receptor.core.policy.ModeMoveUp
import receptor.core.policy.PhoneSwitchChange
import receptor.core.policy.RiskyShareChoice
import receptor.core.sandbox.SandboxLimit
import receptor.core.sandbox.SandboxPlan
import receptor.core.toAndList

class PermissionAsker internal constructor(private val app: BrokerApp, private val context: Context, private val fp: Fingerprint) {
    internal var pendingProgramsStop by mutableStateOf<ProgramsStopAsk?>(null)
    internal var pendingMoveUp by mutableStateOf<MoveUpAsk?>(null)
    internal var pendingInternet by mutableStateOf<InternetAsk?>(null)
    internal var pendingSandboxFiles by mutableStateOf<SandboxFilesAsk?>(null)
    internal var sandboxNotice by mutableStateOf<SandboxNotice?>(null)

    private fun buildOwner(prompt: String, connectionId: String? = null, agentName: String = "") =
        object : OwnerConfirmation {
            override fun askFingerprint(then: () -> Unit) = fp.ask(prompt, then = then)

            override fun confirmProgramsStop(sandbox: SandboxPlan, then: () -> Unit) {
                pendingProgramsStop = ProgramsStopAsk.OneAgent(agentName, sandbox, then)
            }

            override fun confirmMoveUp(target: ModeMoveUp.Target, plan: AgentPlan, sandbox: SandboxPlan, then: (() -> Unit)?) {
                val id = connectionId ?: return
                app.scope.launch {
                    val moveUp = OwnerPermissions.getMoveUp(app, id, target, plan, sandbox, app.savedPins.read())
                    withContext(Dispatchers.Main) { pendingMoveUp = MoveUpAsk(agentName, moveUp, then) }
                }
            }

            override fun confirmInternet(then: () -> Unit) {
                pendingInternet = InternetAsk(connectionId?.let(app.sandboxUsages::findLast), then)
            }

            override fun chooseSandboxFiles(change: AgentChange, then: (keepsFiles: Boolean) -> Unit) {
                val id = connectionId ?: return
                pendingSandboxFiles = SandboxFilesAsk(agentName, change, app.sandboxUsages.findLast(id), OwnerPermissions.getSandboxStops(app, id), then)
            }

            override fun showNoSandbox(code: CodeAccess) {
                sandboxNotice = SandboxNotice.NoSlot(code)
            }

            override fun showSetupStillRunning() {
                sandboxNotice = SandboxNotice.SetupStillRunning(agentName)
            }
        }

    fun askAgent(
        connectionId: String,
        agentName: String,
        change: AgentChange,
        confirmInternet: Boolean = true,
        onApplied: () -> Unit = {},
    ) {
        val owner = buildOwner(toFingerprintPrompt(agentName, change, context::getStringWithArgs), connectionId, agentName)
        OwnerPermissions.askAgent(app, connectionId, change, owner, confirmInternet = confirmInternet, onApplied = onApplied)
    }

    fun askSandboxLimit(connectionId: String, agentName: String, limit: SandboxLimit) {
        val prompt = context.getString(R.string.sandbox_limit_fingerprint, agentName, limit.gigabytes)
        OwnerPermissions.askSandboxLimit(app, connectionId, limit, buildOwner(prompt))
    }

    fun askAgentAbility(connectionId: String, agentName: String, change: AgentAbilityChange) {
        val prompt = context.getString(R.string.abilities_agent_turn_on_ask, Abilities.getName(change.ability, app.features), agentName)
        OwnerPermissions.askAgentAbility(app, connectionId, change, buildOwner(prompt))
    }

    fun narrowEveryAgent(mode: AgentMode) {
        OwnerPermissions.narrowEveryAgent(app, mode) { pendingProgramsStop = ProgramsStopAsk.EveryAgent(it) }
    }

    internal fun narrowAgent(connectionId: String, mode: AgentMode) {
        OwnerPermissions.narrowAgent(app, connectionId, mode) { name, then -> pendingProgramsStop = ProgramsStopAsk.OneAgentKeepingFiles(name, then) }
    }

    internal fun askPhoneSwitch(abilities: Set<AbilityId>, prompt: String, onApplied: () -> Unit) {
        OwnerPermissions.askPhoneSwitch(app, AbilitySwitches.Selection.PhoneOnly(abilities), buildOwner(prompt), onApplied)
    }

    fun askPhoneSwitch(
        change: PhoneSwitchChange.SetRisky,
        saveFirst: () -> Boolean = { true },
        agentChoices: Map<String, RiskyShareChoice> = emptyMap(),
        onApplied: () -> Unit = {},
    ) {
        val prompt = context.getString(R.string.abilities_risk_turn_on_ask, Risks.titleOf(change.ability))
        OwnerPermissions.askPhoneSwitch(app, change, buildOwner(prompt), saveFirst, agentChoices, onApplied)
    }

    fun turnPhoneAbilityOff(id: AbilityId) = OwnerPermissions.turnPhoneAbilityOff(app, id)

    fun askToUseHealthTypes(types: Set<String>) {
        OwnerPermissions.askToUseHealthTypes(app, types, buildOwner(context.getString(R.string.abilities_health_more_ask)))
    }

    internal fun askToShareAbility(ability: AbilityId, agentChoices: Map<String, Boolean>, onApplied: () -> Unit) {
        val shared = Abilities.find(ability, app.features) ?: return
        val title = context.getString(shared.title)
        val prompt = context.getString(R.string.abilities_share_title, title)
        OwnerPermissions.askPhoneSwitch(app, AbilitySwitches.Selection.Share(ability, agentChoices), buildOwner(prompt), onApplied)
    }

    internal fun askToShareWithAgent(abilities: Set<AbilityId>, agent: Connection, onApplied: () -> Unit) {
        val titles = abilities.mapNotNull { Abilities.find(it, app.features) }.map { context.getString(it.title) }
        val prompt = context.getString(R.string.abilities_agent_turn_on_ask, titles.toAndList(), agent.name)
        OwnerPermissions.askPhoneSwitch(app, AbilitySwitches.Selection.ForAgent(abilities, agent.id), buildOwner(prompt), onApplied)
    }

    fun askAllowSite(pattern: SitePattern, onApplied: () -> Unit = {}) {
        OwnerPermissions.askAllowSites(app, listOf(pattern), buildOwner(toAllowOneSitePrompt(context, pattern)), onApplied)
    }

    internal fun askAllowSites(toAllow: StarterSitesToAllow, onApplied: () -> Unit = {}) {
        OwnerPermissions.askAllowSites(app, toAllow.patterns, buildOwner(toAllowSitesPrompt(context, toAllow)), onApplied)
    }

    fun removeAllowedSite(pattern: SitePattern) = OwnerPermissions.removeAllowedSite(app, pattern)

    fun blockSite(pattern: SitePattern) = OwnerPermissions.blockSite(app, pattern)

    fun askRemoveBlockedSite(pattern: SitePattern) {
        val prompt = context.getString(R.string.sites_unblock_title, pattern.canonical)
        OwnerPermissions.askRemoveBlockedSite(app, pattern, buildOwner(prompt))
    }
}

internal fun toFingerprintPrompt(agentName: String, change: AgentChange, getText: (Int, List<Any>) -> String): String = when (change) {
    is AgentChange.UseMode -> getText(R.string.mode_fingerprint_mode, listOf(agentName, change.mode.label))
    is AgentChange.NarrowTo -> getText(R.string.mode_fingerprint_mode, listOf(agentName, change.mode.label))
    is AgentChange.SetActs -> getText(R.string.mode_fingerprint_act, listOf(agentName))
    is AgentChange.SetAsksEveryStep -> getText(R.string.mode_fingerprint_every_step, listOf(agentName))
    is AgentChange.SetCode -> getText(R.string.mode_fingerprint_code, listOf(agentName))
    is AgentChange.SetRiskyAbility -> getText(R.string.abilities_agent_turn_on_ask, listOf(Risks.titleOf(change.ability), agentName))
    is AgentChange.SetAnyApp -> getText(R.string.abilities_any_app_ask, listOf(agentName))
    is AgentChange.SetAsking -> getText(R.string.common_stop_asking_about, listOf(agentName, change.kind.noun))
    is AgentChange.SetAsksAfterReading -> getText(R.string.mode_fingerprint_after_reading, listOf(agentName))
    is AgentChange.SetInternet -> when (change.access) {
        InternetAccess.ALLOWED_SITES -> getText(R.string.sandbox_internet_allowed_fingerprint, listOf(agentName))
        InternetAccess.ANY_SITE, InternetAccess.OFF -> getText(R.string.sandbox_internet_fingerprint, listOf(agentName))
    }
}

internal fun toAllowSitesPrompt(
    toAllow: StarterSitesToAllow,
    getSingle: (SitePattern) -> String,
    getMany: (Int) -> String,
): String {
    val onlyHost = toAllow.sites.singleOrNull()?.patterns?.singleOrNull()
    return if (onlyHost != null) getSingle(onlyHost) else getMany(toAllow.siteCount)
}

private fun toAllowOneSitePrompt(context: Context, pattern: SitePattern): String =
    context.getString(R.string.sites_allow_ask, pattern.canonical)

private fun toAllowSitesPrompt(context: Context, toAllow: StarterSitesToAllow): String = toAllowSitesPrompt(
    toAllow = toAllow,
    getSingle = { toAllowOneSitePrompt(context, it) },
    getMany = { context.resources.getCountedString(R.string.sites_allow_many_ask_one, R.string.sites_allow_many_ask_other, it, it) },
)

@Composable
fun rememberPermissionAsker(app: BrokerApp): PermissionAsker {
    val context = LocalContext.current
    val fp = rememberFingerprint()
    val asker = remember(app, context, fp) { PermissionAsker(app, context, fp) }
    asker.pendingProgramsStop?.let { ask -> ProgramsStopSheet(ask) { asker.pendingProgramsStop = null } }
    asker.pendingMoveUp?.let { ask -> MoveUpSheet(ask, asker) { asker.pendingMoveUp = null } }
    asker.pendingInternet?.let { ask -> InternetSheet(ask) { asker.pendingInternet = null } }
    asker.pendingSandboxFiles?.let { ask -> SandboxFilesSheet(ask) { asker.pendingSandboxFiles = null } }
    asker.sandboxNotice?.let { notice -> SandboxNoticeDialog(notice) { asker.sandboxNotice = null } }
    return asker
}
