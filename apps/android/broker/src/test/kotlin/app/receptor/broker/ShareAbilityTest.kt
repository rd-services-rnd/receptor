package app.receptor.broker

import app.receptor.broker.abilities.AbilitySwitches
import app.receptor.broker.agents.OwnerConfirmation
import receptor.core.abilities.AbilityId
import receptor.core.audit.AuditAction
import receptor.core.auth.Connection
import receptor.core.policy.AgentChange
import receptor.core.policy.AgentPlan
import receptor.core.policy.CodeAccess
import receptor.core.policy.ModeMoveUp
import receptor.core.sandbox.SandboxPlan
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ShareAbilityTest {
    private val ability = AbilityId.LOCATION
    private val claude = connection("claude", "Claude")
    private val gemini = connection("gemini", "Gemini")
    private var connections = listOf(claude, gemini)
    private val enabledAbilities = mutableSetOf<AbilityId>()
    private var fingerprint: (() -> Unit)? = null
    private var fingerprints = 0
    private var transactions = 0
    private var isWriting = false
    private var applied = false
    private val stored = mutableMapOf<String, Boolean>()
    private val choices = mutableMapOf(claude.id to false, gemini.id to true)
    private val entries = mutableListOf<Pair<AuditAction, String>>()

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

    @Test fun oneFingerprintTurnsThePhoneOnAndSavesTheChosenAgentsWithAuditEntries() {
        askToShare(mapOf(claude.id to true, gemini.id to false))

        assertEquals(1, fingerprints)
        assertEquals(0, transactions)
        assertFalse(ability in enabledAbilities)
        assertFalse(applied)
        assertEquals(mapOf(claude.id to false, gemini.id to true), choices)
        assertEquals(emptyList(), entries)

        requireNotNull(fingerprint).invoke()

        assertTrue(ability in enabledAbilities)
        assertTrue(applied)
        assertEquals(1, fingerprints)
        assertEquals(1, transactions)
        assertEquals(mapOf(claude.id to true, gemini.id to false), choices)
        assertEquals(
            listOf(AuditAction.ABILITY_ON to "Location", AuditAction.ABILITY_OFF to "Gemini: Location"),
            entries,
        )
    }

    @Test fun aShareTheOwnerDoesNotConfirmSavesAndRecordsNothing() {
        askToShare(mapOf(claude.id to true, gemini.id to false))

        assertEquals(0, transactions)
        assertEquals(emptySet(), enabledAbilities)
        assertEquals(emptyMap(), stored)
        assertEquals(mapOf(claude.id to false, gemini.id to true), choices)
        assertEquals(emptyList(), entries)
    }

    @Test fun aConnectionThatChangesDuringTheFingerprintDoesNotInheritAnAgentChoice() {
        askToShare(mapOf(claude.id to true, gemini.id to true))
        val replacement = connection("claude-reconnected", "Claude")
        connections = listOf(gemini, replacement)
        choices.remove(claude.id)

        requireNotNull(fingerprint).invoke()

        assertEquals(mapOf(gemini.id to true, replacement.id to false), choices)
        assertEquals(
            listOf(AuditAction.ABILITY_ON to "Location", AuditAction.ABILITY_OFF to "Claude: Location"),
            entries,
        )
    }

    @Test fun aStaleConfirmationDoesNotOverwriteChoicesAfterSharing() {
        askToShare(mapOf(claude.id to true, gemini.id to false))
        enabledAbilities += ability

        requireNotNull(fingerprint).invoke()

        assertFalse(applied)
        assertEquals(mapOf(claude.id to false, gemini.id to true), choices)
        assertEquals(emptyList(), entries)
    }

    @Test fun oneFingerprintTurnsOnTheSelectedPhoneAbilitiesAndKeepsAgentChoices() {
        val notifications = AbilityId.NOTIFICATIONS
        val contacts = AbilityId.CONTACTS
        askToEnable(AbilitySwitches.Selection.PhoneOnly(linkedSetOf(ability, notifications, contacts)))

        assertEquals(1, fingerprints)
        assertEquals(0, transactions)
        assertEquals(emptySet(), enabledAbilities)
        enabledAbilities += contacts

        requireNotNull(fingerprint).invoke()

        assertEquals(1, transactions)
        assertTrue(applied)
        assertEquals(setOf(ability, notifications, contacts), enabledAbilities)
        assertEquals(mapOf(claude.id to false, gemini.id to true), choices)
        assertEquals(
            listOf(AuditAction.ABILITY_ON to "Location", AuditAction.ABILITY_ON to "Notifications"),
            entries,
        )
    }

    @Test fun theWizardCanContinueWhenItsSelectionWasAlreadyEnabledDuringTheFingerprint() {
        askToEnable(AbilitySwitches.Selection.PhoneOnly(setOf(ability)))
        enabledAbilities += ability

        requireNotNull(fingerprint).invoke()

        assertTrue(applied)
        assertEquals(emptyList(), entries)
        assertEquals(mapOf(claude.id to false, gemini.id to true), choices)
    }

    @Test fun anAgentLeftOffRecordsNothingAndStaysOff() {
        stored[claude.id] = false
        askToShare(mapOf(claude.id to false, gemini.id to true))

        requireNotNull(fingerprint).invoke()

        assertEquals(false, choices[claude.id])
        assertEquals(false, stored[claude.id])
        assertEquals(listOf(AuditAction.ABILITY_ON to "Location"), entries)
    }

    @Test fun switchingAStoredOffAgentOnInTheSheetRecordsIt() {
        stored[claude.id] = false
        askToShare(mapOf(claude.id to true, gemini.id to true))

        requireNotNull(fingerprint).invoke()

        assertEquals(true, choices[claude.id])
        assertEquals(true, stored[claude.id])
        assertEquals(
            listOf(AuditAction.ABILITY_ON to "Location", AuditAction.ABILITY_ON to "Claude: Location"),
            entries,
        )
    }

    private fun askToShare(agentChoices: Map<String, Boolean>) =
        askToEnable(AbilitySwitches.Selection.Share(ability, agentChoices))

    private fun askToEnable(selection: AbilitySwitches.Selection) {
        val switches = AbilitySwitches(
            saveSwitch = { id, isOn ->
                assertTrue(isWriting)
                assertTrue(isOn)
                enabledAbilities += id
            },
            getFeatures = { receptor.core.features.Features.BASE },
            record = { action, detail ->
                assertTrue(isWriting)
                entries += action to detail
            },
        )
        switches.askToEnable(
            selection, owner,
            transaction = { write ->
                transactions++
                isWriting = true
                write().also { isWriting = false }
            },
            isPhoneOn = { it in enabledAbilities },
            isAgentOn = { id, _ -> stored[id] ?: true },
            listConnections = { connections },
            saveAgentSwitch = { id, abilityId, isOn ->
                assertTrue(isWriting)
                assertTrue(selection is AbilitySwitches.Selection.Share)
                assertEquals(ability, abilityId)
                choices[id] = isOn
                stored[id] = isOn
            },
            onApplied = {
                assertFalse(isWriting)
                applied = true
            },
        )
    }

    private fun connection(id: String, name: String) =
        Connection(id, "client", name, "https://example.com/", "grant", 1, 1)
}
