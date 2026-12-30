package app.receptor.broker.agents

import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.notify.BrokerNotifications
import app.receptor.broker.risk.Risks
import app.receptor.broker.risk.SiteRules
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.abilities.AbilitySwitches
import app.receptor.broker.sandbox.SandboxLeaving
import receptor.core.abilities.AbilityId
import receptor.core.audit.AuditAction
import receptor.core.audit.AuditActor
import receptor.core.auth.Connection
import receptor.core.cli.CommandFailure
import receptor.core.net.SiteListEntry
import receptor.core.net.SitePattern
import receptor.core.modules.pin.SavedPinList
import receptor.core.policy.AgentAbilityChange
import receptor.core.policy.AgentChange
import receptor.core.policy.AgentMode
import receptor.core.policy.AgentPlan
import receptor.core.policy.AgentRemoval
import receptor.core.policy.ModeMoveUp
import receptor.core.policy.CodeAccess
import receptor.core.sandbox.SandboxLimit
import receptor.core.sandbox.SandboxPlan
import receptor.core.sandbox.SandboxStops
import receptor.core.shared.SharedItem
import receptor.core.policy.AgentRecord
import receptor.core.policy.PhoneSwitchChange
import receptor.core.policy.RiskyAbilityId
import receptor.core.policy.RiskyShareChoice
import receptor.core.wire.ExecMode

object OwnerPermissions {
    data class Agent(val connection: Connection, val record: AgentRecord)

    fun findAgent(app: BrokerApp, connectionId: String): AgentRecord? = app.prefs.findAgent(connectionId)

    fun listAgents(app: BrokerApp): List<Agent> =
        app.auth.connections().mapNotNull { c -> findAgent(app, c.id)?.let { Agent(c, it) } }

    fun anyAgentRunsCode(app: BrokerApp): Boolean = listAgents(app).any { it.record.settings.code.runsCode }

    fun getExecMode(app: BrokerApp, connectionId: String): ExecMode = findAgent(app, connectionId)?.settings?.code?.execMode ?: ExecMode.RECEPTOR

    internal fun saveAtSignIn(app: BrokerApp, connection: Connection, mode: AgentMode, excluded: Set<AbilityId> = emptySet(), included: Set<AbilityId> = emptySet()) {
        saveInitialAgent(connection.id, mode, excluded, included, app.prefs::saveAgent, app.prefs::setAgentAbility)
    }

    internal fun saveInitialAgent(
        connectionId: String,
        mode: AgentMode,
        excluded: Set<AbilityId>,
        included: Set<AbilityId> = emptySet(),
        saveRecord: (String, AgentRecord) -> Unit,
        setAbility: (String, AbilityId, Boolean) -> Unit,
    ) {
        saveRecord(connectionId, AgentRecord.build(toModeBeforeSandbox(mode)))
        excluded.forEach { setAbility(connectionId, it, false) }
        included.forEach { setAbility(connectionId, it, true) }
    }

    private fun toModeBeforeSandbox(mode: AgentMode): AgentMode = if (mode.settings.code.runsCode) AgentMode.AT_SIGN_IN else mode

    internal fun recordSignInExclusions(app: BrokerApp, connection: Connection, excluded: Set<AbilityId>) {
        excluded.forEach { ability ->
            AbilitySwitches.recordAgentChange(connection.name, AgentAbilityChange(ability, isOn = false), app.features) { action, detail ->
                app.audit.record(AuditActor.OWNER, action, detail)
            }
        }
    }

    internal fun turnOnAtSignIn(app: BrokerApp, connection: Connection, ability: AbilityId, items: List<SharedItem>) {
        val alreadyConfirmed = FingerprintConfirmation { then -> then() }
        askPhoneSwitch(app, AbilitySwitches.Selection.ForAgent(setOf(ability), connection.id), alreadyConfirmed) {
            items.forEach { app.sharedFiles.owner.setAccess(it, connection, isShared = true) }
        }
    }

    internal fun startSignInSandbox(app: BrokerApp, connection: Connection, mode: AgentMode) {
        buildWrites(app, connection).moveToSignInMode(mode) { code, write -> app.sandboxSetups.showNoSlot(connection.id, code, write) }
    }

    fun getSandboxSetupPlan(app: BrokerApp, connectionId: String): SandboxPlan {
        val code = findAgent(app, connectionId)?.settings?.code ?: return SandboxPlan.NotNeeded
        if (app.sandboxStore.find(connectionId) != null || app.sandboxSetups.isRunning(connectionId)) return SandboxPlan.NotNeeded
        return app.sandboxes.getPlan(connectionId, code)
    }

    fun startSandboxSetup(app: BrokerApp, connectionId: String) {
        val record = findAgent(app, connectionId) ?: return
        val plan = getSandboxSetupPlan(app, connectionId) as? SandboxPlan.Ready ?: return
        val write = AgentWrite(
            saveIfUnchanged = { app.prefs.saveAgentIfUnchanged(connectionId, before = record, after = record) },
            onSaved = { OwnerPermissionSandboxWrites.afterWrite(app) },
        )
        app.sandboxSetups.start(connectionId, plan, write)
    }

    fun askSandboxLimit(app: BrokerApp, connectionId: String, limit: SandboxLimit, owner: OwnerConfirmation) {
        val connection = app.auth.connections().firstOrNull { it.id == connectionId } ?: return
        askSandboxLimit(
            app.prefs.getSandboxLimit(connectionId), limit, owner,
            saveIfConnected = { app.prefs.saveSandboxLimit(connectionId, limit) },
            onSaved = {
                app.audit.record(AuditActor.OWNER, AuditAction.SANDBOX_LIMIT, "${connection.name}: ${limit.gigabytes} GB")
                app.changed()
            },
            recordFailure = BrokerLog::recordFailure,
        )
    }

    internal fun askSandboxLimit(
        before: SandboxLimit,
        limit: SandboxLimit,
        owner: OwnerConfirmation,
        saveIfConnected: () -> Boolean,
        onSaved: () -> Unit,
        recordFailure: (String) -> Unit,
    ) {
        if (before == limit) return
        val apply = { if (saveIfConnected()) onSaved() else recordFailure(SANDBOX_LIMIT_LOST_EVENT) }
        if (limit.isRaiseFrom(before)) owner.askFingerprint(apply) else apply()
    }

    fun getMoveUp(app: BrokerApp, connectionId: String, target: ModeMoveUp.Target, plan: AgentPlan, sandbox: SandboxPlan, pins: SavedPinList): ModeMoveUp = ModeMoveUp.build(
        target,
        plan,
        sandbox,
        riskNow = Risks.level(app, pins),
        riskAfter = Risks.levelWith(app, connectionId, plan.after.settings, pins),
        runningJobs = app.sandboxUsages.findLast(connectionId)?.runningJobs,
    )

    fun getSandboxStops(app: BrokerApp, connectionId: String): SandboxStops =
        SandboxStops.build(app.sandboxUsages.findLast(connectionId), app.triggers.list(connectionId).map { it.action })

    fun getRemoval(app: BrokerApp, connectionId: String): AgentRemoval =
        AgentRemoval.build(app.sandboxes.findOwn(connectionId) != null, app.sandboxUsages.findLast(connectionId), app.triggers.list(connectionId).size)

    fun removeAgent(app: BrokerApp, connectionId: String): Boolean =
        removeAgent(app, connectionId, AuditAction.REVOKE)

    internal fun removeAgent(app: BrokerApp, connectionId: String, action: AuditAction): Boolean {
        val name = app.auth.connections().firstOrNull { it.id == connectionId }?.name.orEmpty()
        return removeAgent(connectionId, app.sandboxSetups::cancel, OwnerPermissionSandboxWrites.buildLeaving(app, name)) { app.revokeConnection(connectionId, action) }
    }

    internal fun removeAgent(
        connectionId: String,
        cancelSetup: (String) -> Unit,
        leaving: SandboxLeaving,
        disconnect: () -> Boolean,
    ): Boolean {
        cancelSetup(connectionId)
        return leaving.remove(connectionId, disconnect)
    }

    internal fun disconnectAgent(connectionId: String, cancelSetup: (String) -> Unit, disconnect: () -> Boolean): Boolean {
        cancelSetup(connectionId)
        return disconnect()
    }

    internal fun disconnectAllAgents(connectionIds: List<String>, cancelSetup: (String) -> Unit, disconnect: (String) -> Unit) {
        connectionIds.forEach { connectionId ->
            cancelSetup(connectionId)
            disconnect(connectionId)
        }
    }

    fun deleteKeptSandbox(app: BrokerApp, connectionId: String) {
        val name = app.auth.connections().firstOrNull { it.id == connectionId }?.name.orEmpty()
        OwnerPermissionSandboxWrites.buildLeaving(app, name).deleteKept(connectionId)
    }

    fun askAgent(
        app: BrokerApp,
        connectionId: String,
        change: AgentChange,
        owner: OwnerConfirmation,
        confirmInternet: Boolean = true,
        onApplied: () -> Unit = {},
    ) {
        val connection = app.auth.connections().firstOrNull { it.id == connectionId } ?: return
        val before = findAgent(app, connectionId) ?: return
        if (!connection.kind.permits(change.plan(before).after.settings)) return
        buildWrites(app, connection).ask(change, owner, confirmInternet = confirmInternet, onApplied = onApplied)
    }

    fun askAgentAbility(app: BrokerApp, connectionId: String, change: AgentAbilityChange, owner: OwnerConfirmation) {
        val connection = app.auth.connections().firstOrNull { it.id == connectionId } ?: return
        if (!app.prefs.isAbilityOn(change.ability) || app.prefs.isAgentAbilityOn(connectionId, change.ability) == change.isOn) return
        AbilitySwitches.askAgent(
            connection.name,
            change,
            owner,
            saveIfChanged = { saveAgentAbilityIfChanged(app, connectionId, change) },
            getFeatures = { app.features },
            record = { actor, action, detail ->
                if (change.ability == AbilityId.LOCATION) app.places.invalidate()
                app.audit.record(actor, action, detail)
                dismissTriedNowOn(app)
                app.changed()
            },
        )
    }

    private fun dismissTriedNowOn(app: BrokerApp) {
        app.notices.dismissTriedNowOn { connectionId, ability ->
            AbilityId.find(ability)?.let { Abilities.toChoice(app.prefs, connectionId, it).isOn } == true
        }
        app.permissionRequests.deleteMet()
    }

    private fun saveAgentAbilityIfChanged(app: BrokerApp, connectionId: String, change: AgentAbilityChange): Boolean =
        try {
            app.db.writeForConnection(connectionId) {
                val prefs = app.prefs
                if (!prefs.isAbilityOn(change.ability) || prefs.isAgentAbilityOn(connectionId, change.ability) == change.isOn) {
                    false
                } else {
                    prefs.setAgentAbility(connectionId, change.ability, change.isOn)
                    true
                }
            }
        } catch (e: CommandFailure) {
            BrokerLog.recordFailure("Agent ability change lost its connection")
            false
        }

    fun narrowAgent(app: BrokerApp, connectionId: String, mode: AgentMode, confirmProgramsStop: (agentName: String, then: () -> Unit) -> Unit) {
        val agent = listAgents(app).firstOrNull { it.connection.id == connectionId } ?: return
        narrowAgents(listOf(agent), mode, { then -> confirmProgramsStop(agent.connection.name, then) }) {
            buildWrites(app, it.connection).narrowKeepingFiles(mode)
        }
    }

    fun narrowEveryAgent(app: BrokerApp, mode: AgentMode, confirmProgramsStop: (then: () -> Unit) -> Unit) =
        narrowAgents(listAgents(app), mode, confirmProgramsStop) { buildWrites(app, it.connection).narrowKeepingFiles(mode) }

    internal fun narrowAgents(agents: List<Agent>, mode: AgentMode, confirmProgramsStop: (then: () -> Unit) -> Unit, narrow: (Agent) -> Unit) {
        val after = agents.associate { it.connection.id to AgentChange.NarrowTo(mode).plan(it.record).after }
        val apply = { agents.forEach(narrow) }
        if (stopsPrograms(agents, after)) confirmProgramsStop(apply) else apply()
    }

    fun askPhoneSwitch(
        app: BrokerApp,
        change: PhoneSwitchChange.SetRisky,
        owner: OwnerConfirmation,
        saveFirst: () -> Boolean = { true },
        agentChoices: Map<String, RiskyShareChoice> = emptyMap(),
        onApplied: () -> Unit = {},
    ) = askPhoneSwitch(change, owner, saveFirst) {
        saveAndRecordPhoneSwitch(app, change, agentChoices)
        onApplied()
    }

    private fun turnRiskOn(app: BrokerApp, ability: RiskyAbilityId, agentChoices: Map<String, RiskyShareChoice>) {
        val sharing = RiskySharing(
            listAgents = { listAgents(app) },
            saveIfUnchanged = app.prefs::saveAgentIfUnchanged,
            record = { app.audit.record(AuditActor.OWNER, it.action, it.detail, it.outcome) },
            onSaved = { BrokerNotifications.clearAccessCheckIn(app, it) },
        )
        Risks.turnOnAfterOwnerFingerprint(app, ability) { sharing.saveAndRecord(ability, agentChoices) }
    }

    internal fun askPhoneSwitch(change: PhoneSwitchChange.SetRisky, owner: OwnerConfirmation, saveFirst: () -> Boolean, saveAndRecord: () -> Unit) {
        val apply = { if (saveFirst()) saveAndRecord() }
        if (change.needsFingerprint) owner.askFingerprint(apply) else apply()
    }

    fun askToUseHealthTypes(app: BrokerApp, types: Set<String>, owner: OwnerConfirmation, onApplied: () -> Unit = {}) {
        askToUseHealthTypes(
            types, owner,
            readChosen = { app.prefs.chosen(AbilityId.HEALTH) },
            saveChosen = { app.prefs.setChosen(AbilityId.HEALTH, it) },
            record = { app.audit.record(AuditActor.OWNER, AuditAction.ABILITY_ON, Abilities.getName(AbilityId.HEALTH, app.features)) },
            onApplied = {
                dismissTriedNowOn(app)
                app.changed()
                onApplied()
            },
        )
    }

    internal fun askToUseHealthTypes(
        types: Set<String>,
        owner: OwnerConfirmation,
        readChosen: () -> Set<String>,
        saveChosen: (Set<String>) -> Unit,
        record: () -> Unit,
        onApplied: () -> Unit,
    ) {
        if (types.isEmpty()) return
        owner.askFingerprint {
            saveChosen(readChosen() + types)
            record()
            onApplied()
        }
    }

    fun turnPhoneAbilityOff(app: BrokerApp, id: AbilityId) = saveAndRecordPhoneSwitch(app, PhoneSwitchChange.SetAbility(id, false))

    fun askAllowSites(app: BrokerApp, patterns: List<SitePattern>, owner: OwnerConfirmation, onApplied: () -> Unit = {}) {
        askAllowSites(
            patterns = patterns,
            owner = owner,
            readAllowed = app.prefs::allowedSites,
            readBlocked = app.prefs::blockedSites,
            allow = { SiteRules.allow(app, it) },
            onApplied = onApplied,
        )
    }

    internal fun askAllowSites(
        patterns: List<SitePattern>,
        owner: OwnerConfirmation,
        readAllowed: () -> List<SitePattern>,
        readBlocked: () -> List<SitePattern>,
        allow: (List<SitePattern>) -> Unit,
        onApplied: () -> Unit,
    ) {
        val allowed = readAllowed()
        val blocked = readBlocked()
        val pending = patterns.distinctBy { it.canonical }.filterNot { SiteListEntry.isAlreadyAllowed(allowed, blocked, it) }
        if (pending.isEmpty()) return onApplied()
        owner.askFingerprint {
            allow(pending)
            onApplied()
        }
    }

    fun removeAllowedSite(app: BrokerApp, pattern: SitePattern) = SiteRules.removeAllowed(app, pattern)

    fun blockSite(app: BrokerApp, pattern: SitePattern) = SiteRules.block(app, pattern)

    fun askRemoveBlockedSite(app: BrokerApp, pattern: SitePattern, owner: OwnerConfirmation) {
        val apply = { SiteRules.removeBlocked(app, pattern) }
        if (SiteRules.needsFingerprintToUnblock(app.prefs.allowedSites(), pattern)) owner.askFingerprint(apply) else apply()
    }

    internal fun askPhoneSwitch(
        app: BrokerApp,
        selection: AbilitySwitches.Selection,
        owner: FingerprintConfirmation,
        onApplied: () -> Unit,
    ) {
        buildAbilitySwitches(app).askToEnable(
            selection, owner,
            transaction = app.auditedWrites::transaction,
            isPhoneOn = app.prefs::isAbilityOn,
            isAgentOn = app.prefs::isAgentAbilityOn,
            listConnections = app.auth::connections,
            saveAgentSwitch = app.prefs::setAgentAbility,
            onApplied = {
                if (AbilityId.LOCATION in selection.abilities) app.places.invalidate()
                dismissTriedNowOn(app)
                app.changed()
                onApplied()
            },
        )
    }

    private fun buildWrites(app: BrokerApp, connection: Connection) = OwnerPermissionSandboxWrites.buildWrites(
        app, connection,
        saveRecordIfUnchanged = { before, after -> app.prefs.saveAgentIfUnchanged(connection.id, before, after) },
        stopsPrograms = { after -> stopsPrograms(listAgents(app), mapOf(connection.id to after)) },
    )

    private fun stopsPrograms(agents: List<Agent>, after: Map<String, AgentRecord>): Boolean = agents.any { agent ->
        val next = after[agent.connection.id] ?: return@any false
        agent.record.settings.code.runsCode && agent.record.settings.code != next.settings.code
    }

    private fun saveAndRecordPhoneSwitch(app: BrokerApp, change: PhoneSwitchChange, agentChoices: Map<String, RiskyShareChoice> = emptyMap()) {
        when (change) {
            is PhoneSwitchChange.SetRisky ->
                if (change.isOn) turnRiskOn(app, change.ability, agentChoices) else Risks.turnOffForOwner(app, change.ability)
            is PhoneSwitchChange.SetAbility ->
                buildAbilitySwitches(app).saveAndRecord(change)
        }
        if (change is PhoneSwitchChange.SetAbility && change.ability == AbilityId.LOCATION) {
            app.places.invalidate()
        }
        app.changed()
    }

    private fun buildAbilitySwitches(app: BrokerApp) =
        AbilitySwitches(app.prefs::setAbility, { app.features }) { action, detail -> app.audit.record(AuditActor.OWNER, action, detail) }

    internal const val SANDBOX_LIMIT_LOST_EVENT = "Sandbox limit change lost its connection"
}
