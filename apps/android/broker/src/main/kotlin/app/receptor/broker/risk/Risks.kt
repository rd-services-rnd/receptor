package app.receptor.broker.risk

import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.R
import app.receptor.broker.agents.CallingAgent
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.pin.Unlock
import receptor.core.apps.AppLabels.Fallback
import androidx.annotation.StringRes
import receptor.core.audit.AuditAction
import receptor.core.audit.AuditActor
import receptor.core.audit.RiskAuditDetail
import receptor.core.modules.ModuleInterface.Standard
import receptor.core.prefs.StoredKey.Family
import receptor.core.prefs.StoredSwitch
import receptor.core.policy.AgentSettings
import receptor.core.policy.RiskLevel
import receptor.core.modules.pin.SavedPinList
import receptor.core.policy.RiskSummary
import receptor.core.policy.RiskyAbilityId

object Risks {
    enum class Switch(val ability: RiskyAbilityId, @StringRes val line: Int) {
        READ_CODES(RiskyAbilityId.READ_CODES, R.string.risk_line_read_codes),
        PASS_CODES(RiskyAbilityId.PASS_CODES, R.string.risk_line_pass_codes),
        PASSWORDS(RiskyAbilityId.PASSWORDS, R.string.risk_line_passwords),
        SETTINGS(RiskyAbilityId.SETTINGS, R.string.risk_line_settings),
        PERMISSIONS(RiskyAbilityId.PERMISSIONS, R.string.risk_line_permissions),
        FULL_ACCESS(RiskyAbilityId.FULL_ACCESS, R.string.risk_line_full_access),
        UNLOCK_PIN(RiskyAbilityId.UNLOCK_PIN, R.string.risk_line_unlock_pin),
        SELF_SCREENS(RiskyAbilityId.SELF_SCREENS, R.string.risk_line_self_screens),
        SELF_APPROVE(RiskyAbilityId.SELF_APPROVE, R.string.risk_line_self_approve),
        CAMERA(RiskyAbilityId.CAMERA, R.string.risk_line_camera),
        ;

        val title: String get() = RiskAuditDetail.titleOf(ability)
        val id: String get() = ability.key
        val level: RiskLevel get() = ability.level
    }

    val IMPOSSIBLE = listOf(
        R.string.risk_impossible_call_recording,
        R.string.risk_impossible_ungranted_access,
        R.string.risk_impossible_fingerprint,
    )

    @Volatile var app: BrokerApp? = null

    private val switching = Any()

    fun parseStored(app: BrokerApp, ability: RiskyAbilityId): StoredSwitch =
        StoredSwitch.parse(app.db.find(Family.RISK.toKey(ability.key))).also {
            if (it == StoredSwitch.OTHER) BrokerLog.recordFailure("Invalid stored risk switch")
        }

    fun listOffered(app: BrokerApp): List<Switch> = app.features.listRiskyAbilities().map { ability -> Switch.entries.first { it.ability == ability } }

    fun listStored(app: BrokerApp): Map<RiskyAbilityId, StoredSwitch> = app.features.listRiskyAbilities().associateWith { parseStored(app, it) }

    fun <T> readBetweenSwitches(read: () -> T): T = synchronized(switching, read)

    private fun saveAndRecord(app: BrokerApp, actor: String, ability: RiskyAbilityId, isOn: Boolean, action: AuditAction, detail: String) {
        synchronized(switching) {
            app.db.save(Family.RISK.toKey(ability.key), if (isOn) "1" else "0")
            app.audit.record(actor, action, detail)
        }
    }

    fun titleOf(ability: RiskyAbilityId): String = Switch.entries.first { it.ability == ability }.title

    fun isOnForCallingAgent(s: Switch): Boolean = app?.let {
        isSwitchedOn(it, s) && (s != Switch.UNLOCK_PIN || !it.lockPinDeletion.isPending())
    } == true && CallingAgent.canUseRiskyAbility(s.ability)

    fun isSwitchedOn(app: BrokerApp, s: Switch): Boolean = s.ability in app.features.listRiskyAbilities() && parseStored(app, s.ability).isOn

    fun turnOnAfterOwnerFingerprint(app: BrokerApp, ability: RiskyAbilityId, saveAgents: () -> Unit = {}) {
        synchronized(switching) {
            app.auditedWrites.transaction {
                saveAndRecord(app, AuditActor.OWNER, ability, isOn = true, AuditAction.RISK_ON, titleOf(ability) + RiskAuditDetail.KEPT_ON_SUFFIX)
                saveAgents()
            }
        }
        app.changed()
    }

    fun turnOffForOwner(app: BrokerApp, ability: RiskyAbilityId) =
        turnOff(app, AuditActor.OWNER, ability, app.modules.findProvider(Standard.SCREEN_PIN.version)?.packageName)

    fun turnOffAfterModuleChange(app: BrokerApp, ability: RiskyAbilityId, previousPinProvider: String?) =
        turnOff(app, AuditActor.SYSTEM, ability, previousPinProvider)

    private fun turnOff(app: BrokerApp, actor: String, ability: RiskyAbilityId, pinProvider: String?) {
        synchronized(switching) {
            if (!turnOff(
                ability, parseStored(app, ability).isOn,
                saveOff = { saveAndRecord(app, actor, ability, isOn = false, AuditAction.RISK_OFF, titleOf(ability)) },
                deleteBasePin = { Unlock.deletePinStoredByBaseApp(app, actor) },
                forgetModulePin = { isBasePinDeleted ->
                    val provider = app.moduleClient.findPinProvider()?.takeIf { it.pkg.packageName == pinProvider }
                    app.lockPinDeletion.forgetAfterSwitchOff(
                        provider, onForgotten = { if (!isBasePinDeleted) app.audit.record(actor, AuditAction.UNLOCK_PIN_FORGOTTEN, "PIN deleted") },
                    )
                },
            )) return
        }
        app.changed()
    }

    internal fun turnOff(
        ability: RiskyAbilityId,
        isOn: Boolean,
        saveOff: () -> Unit,
        deleteBasePin: () -> Boolean,
        forgetModulePin: (isBasePinDeleted: Boolean) -> Unit,
    ): Boolean {
        if (!isOn) return false
        saveOff()
        if (ability.deletesSavedPinWhenOff) forgetModulePin(deleteBasePin())
        return true
    }

    fun listReasons(app: BrokerApp, pins: SavedPinList): List<Pair<String, RiskLevel>> =
        listReasons(app, pins, OwnerPermissions.listAgents(app).map { it.toRiskAgent(it.record.settings) })

    private fun listReasons(app: BrokerApp, pins: SavedPinList, agents: List<RiskSummary.Agent>): List<Pair<String, RiskLevel>> = RiskSummary.listReasons(
        RiskSummary.listSwitchedOn(listStored(app)),
        ::titleOf,
        pins,
        { app.labels.readOrUsePackageName(it, Fallback.ANY_FAILURE) },
        agents,
    )

    fun level(app: BrokerApp, pins: SavedPinList): RiskLevel = RiskSummary.level(listReasons(app, pins))

    fun levelWith(app: BrokerApp, connectionId: String, settings: AgentSettings, pins: SavedPinList): RiskLevel {
        val agents = OwnerPermissions.listAgents(app).map { it.toRiskAgent(if (it.connection.id == connectionId) settings else it.record.settings) }
        return RiskSummary.level(listReasons(app, pins, agents))
    }

    private fun OwnerPermissions.Agent.toRiskAgent(settings: AgentSettings) = RiskSummary.Agent(connection.name, settings)

    fun recordUse(app: BrokerApp, connectionId: String, s: Switch, detail: String) {
        app.audit.record(connectionId, AuditAction.RISK_USED, "${s.title}: $detail")
    }

}
