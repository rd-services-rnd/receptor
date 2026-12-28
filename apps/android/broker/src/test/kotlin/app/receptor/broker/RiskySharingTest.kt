package app.receptor.broker

import app.receptor.broker.agents.AgentSettingRecord
import app.receptor.broker.agents.OwnerConfirmation
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.agents.RiskySharing
import receptor.core.audit.AuditAction
import receptor.core.auth.Connection
import receptor.core.policy.AgentChange
import receptor.core.policy.AgentMode
import receptor.core.policy.AgentPlan
import receptor.core.policy.AgentRecord
import receptor.core.policy.CodeAccess
import receptor.core.policy.ModeChoice
import receptor.core.policy.ModeMoveUp
import receptor.core.policy.PhoneSwitchChange
import receptor.core.policy.RiskyAbilityId
import receptor.core.policy.RiskyShareChoice
import receptor.core.sandbox.SandboxPlan
import kotlin.test.Test
import kotlin.test.assertEquals

class RiskySharingTest {
    private val ability = RiskyAbilityId.READ_CODES
    private val without = AgentRecord(ModeChoice.Custom, AgentMode.CAREFUL.settings.copy(asksAfterReading = false))
    private val with = without.copy(settings = without.settings.copy(riskyAbilities = setOf(ability)))
    private val fullAccess = AgentRecord.build(AgentMode.FULL_ACCESS)
    private val records = linkedMapOf("claude" to without, "gemini" to with, "full" to fullAccess)
    private val entries = mutableListOf<AgentSettingRecord>()
    private val told = mutableListOf<String>()
    private var isPhoneOn = false
    private var fingerprint: (() -> Unit)? = null
    private var fingerprints = 0

    private val owner = object : OwnerConfirmation {
        override fun askFingerprint(then: () -> Unit) {
            fingerprints++
            fingerprint = then
        }

        override fun confirmProgramsStop(sandbox: SandboxPlan, then: () -> Unit) = error("Unexpected programs-stop confirmation")
        override fun confirmInternet(then: () -> Unit) = error("Unexpected internet confirmation")
        override fun confirmMoveUp(target: ModeMoveUp.Target, plan: AgentPlan, sandbox: SandboxPlan, then: (() -> Unit)?) = error("Unexpected move-up confirmation")
        override fun chooseSandboxFiles(change: AgentChange, then: (keepsFiles: Boolean) -> Unit) = error("Unexpected sandbox files choice")
        override fun showNoSandbox(code: CodeAccess) = error("Unexpected no-sandbox notice")
        override fun showSetupStillRunning() = error("Unexpected setup notice")
    }

    private val sharing = RiskySharing(
        listAgents = { records.map { (id, record) -> OwnerPermissions.Agent(connection(id), record) } },
        saveIfUnchanged = { id, before, after -> (records[id] == before).also { if (it) records[id] = after } },
        record = { entries += it },
        onSaved = { told += it },
    )

    @Test fun oneFingerprintTurnsThePhoneOnAndSavesAndRecordsEachChangedAgent() {
        ask("claude" to custom(true), "gemini" to custom(false))
        assertEquals(false, isPhoneOn)
        assertEquals(emptyList(), entries)

        requireNotNull(fingerprint).invoke()

        assertEquals(1, fingerprints)
        assertEquals(true, isPhoneOn)
        assertEquals(mapOf("claude" to with, "gemini" to without, "full" to fullAccess), records.toMap())
        assertEquals(
            listOf(
                AgentSettingRecord(AuditAction.ABILITY_ON, "claude: Read one-time codes"),
                AgentSettingRecord(AuditAction.ABILITY_OFF, "gemini: Read one-time codes"),
            ),
            entries,
        )
        assertEquals(listOf("claude", "gemini"), told)
    }

    @Test fun aSheetTheOwnerDoesNotConfirmSavesAndRecordsNothing() {
        ask("claude" to custom(true), "gemini" to custom(false))

        assertEquals(false, isPhoneOn)
        assertEquals(mapOf("claude" to without, "gemini" to with, "full" to fullAccess), records.toMap())
        assertEquals(emptyList(), entries)
    }

    @Test fun anAgentLeftAsItWasIsNotWrittenOrRecorded() {
        ask("claude" to custom(false), "gemini" to custom(true))
        requireNotNull(fingerprint).invoke()

        assertEquals(mapOf("claude" to without, "gemini" to with, "full" to fullAccess), records.toMap())
        assertEquals(emptyList(), entries)
        assertEquals(emptyList(), told)
    }

    @Test fun anAgentRemovedDuringTheFingerprintIsNotWritten() {
        ask("claude" to custom(true), "gemini" to custom(true))
        records.remove("claude")
        requireNotNull(fingerprint).invoke()

        assertEquals(mapOf("gemini" to with, "full" to fullAccess), records.toMap())
        assertEquals(emptyList(), entries)
    }

    @Test fun anAgentThatChangedModeDuringTheFingerprintIsNotWritten() {
        ask("claude" to custom(true))
        records["claude"] = AgentRecord.build(AgentMode.READ_ONLY)
        requireNotNull(fingerprint).invoke()

        assertEquals(AgentRecord.build(AgentMode.READ_ONLY), records["claude"])
        assertEquals(emptyList(), entries)
    }

    @Test fun anotherSettingChangedDuringTheFingerprintIsKept() {
        ask("claude" to custom(true))
        records["claude"] = without.copy(settings = without.settings.copy(canUseAnyApp = true))
        requireNotNull(fingerprint).invoke()

        assertEquals(with.copy(settings = with.settings.copy(canUseAnyApp = true)), records["claude"])
    }

    @Test fun anAgentWithNoChoiceIsNotWritten() {
        ask()
        requireNotNull(fingerprint).invoke()

        assertEquals(true, isPhoneOn)
        assertEquals(mapOf("claude" to without, "gemini" to with, "full" to fullAccess), records.toMap())
        assertEquals(emptyList(), entries)
    }

    private fun custom(isOn: Boolean) = RiskyShareChoice(ModeChoice.CUSTOM_KEY, isOn)

    private fun ask(vararg choices: Pair<String, RiskyShareChoice>) = OwnerPermissions.askPhoneSwitch(
        PhoneSwitchChange.SetRisky(ability, true), owner, saveFirst = { true },
        saveAndRecord = {
            isPhoneOn = true
            sharing.saveAndRecord(ability, mapOf(*choices))
        },
    )

    private fun connection(id: String) = Connection(id, "client", id, "https://example.com/", "grant", 1, 1)
}
