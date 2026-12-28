package app.receptor.broker

import app.receptor.broker.agents.OwnerConfirmation
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.sandbox.SandboxAssignments
import app.receptor.broker.sandbox.SandboxLeaving
import receptor.core.net.SitePattern
import receptor.core.net.SitePatternResult
import receptor.core.policy.AgentChange
import receptor.core.policy.AgentPlan
import receptor.core.policy.CodeAccess
import receptor.core.policy.ModeMoveUp
import receptor.core.policy.PhoneSwitchChange
import receptor.core.policy.RiskyAbilityId
import receptor.core.sandbox.SandboxAssignment
import receptor.core.sandbox.SandboxLimit
import receptor.core.sandbox.SandboxPlan
import receptor.core.sandbox.SandboxSlot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class OwnerPermissionsTest {
    private var confirm: () -> Unit = {}
    private val owner = object : OwnerConfirmation {
        override fun askFingerprint(then: () -> Unit) {
            confirm = then
        }
        override fun confirmProgramsStop(sandbox: SandboxPlan, then: () -> Unit) = error("a storage limit stops no programs")
        override fun confirmMoveUp(target: ModeMoveUp.Target, plan: AgentPlan, sandbox: SandboxPlan, then: (() -> Unit)?) = error("a storage limit is not a mode")
        override fun confirmInternet(then: () -> Unit) = error("a storage limit is not internet access")
        override fun chooseSandboxFiles(change: AgentChange, then: (keepsFiles: Boolean) -> Unit) = error("a storage limit keeps every file")
        override fun showNoSandbox(code: CodeAccess) = error("a storage limit needs no slot")
        override fun showSetupStillRunning() = error("a storage limit starts no setup")
    }
    private val events = mutableListOf<String>()

    private fun askRaise(isConnected: () -> Boolean) = OwnerPermissions.askSandboxLimit(
        SandboxLimit.DEFAULT, SandboxLimit.entries.last(), owner,
        saveIfConnected = { isConnected().also { if (it) events += "save" } },
        onSaved = { events += "sandbox.limit" },
        recordFailure = { events += it },
    )

    @Test fun aRaisedStorageLimitIsSavedAndRecordedAfterTheFingerprint() {
        askRaise { true }
        assertEquals(emptyList(), events)
        confirm()
        assertEquals(listOf("save", "sandbox.limit"), events)
    }

    @Test fun aStorageLimitConfirmedAfterTheConnectionWentLogsOnceAndRecordsNothing() {
        var isConnected = true
        askRaise { isConnected }
        isConnected = false
        confirm()
        assertEquals(listOf(OwnerPermissions.SANDBOX_LIMIT_LOST_EVENT), events)
    }

    @Test fun removingAnAgentCancelsRunningSetupsBeforeDeletingItsSandbox() {
        val store = MemorySandboxStore()
        val modes = mutableMapOf("first" to CodeAccess.OFFLINE)
        val installed = mapOf(SandboxSlot.OFFLINE1 to 10001)
        val assignments = SandboxAssignments({ modes.toMap() }, store, { installed }, { "1" }, { _, _ -> }, {})
        assignments.findOrAssign("first")
        val order = mutableListOf<String>()
        val leaving = SandboxLeaving(assignments) { id, slot -> order += "delete:$id:${slot.key}" }

        assertTrue(
            OwnerPermissions.removeAgent(
                connectionId = "first",
                cancelSetup = { order += "cancel:$it" },
                leaving = leaving,
                disconnect = {
                    order += "disconnect"
                    true
                },
            ),
        )
        assertEquals(listOf("cancel:first", "disconnect", "delete:first:offline1"), order)
    }

    @Test fun disconnectingAnAgentRetiresItsSandboxWithoutDeletingIt() {
        val store = MemorySandboxStore()
        val modes = mutableMapOf("first" to CodeAccess.OFFLINE)
        val assignments = SandboxAssignments({ modes.toMap() }, store, { mapOf(SandboxSlot.OFFLINE1 to 10001) }, { "1" }, { _, _ -> }, {})
        val assignment = requireNotNull(assignments.findOrAssign("first"))
        val cancelled = mutableListOf<String>()
        OwnerPermissions.disconnectAgent("first", { cancelled += "cancel:$it" }) {
            assignments.retireAllThen("first") { modes.remove("first") }
            true
        }
        assertEquals(listOf("cancel:first"), cancelled)
        assertEquals(assignment, store.findStop(assignment.slot))
    }

    private fun askUnlockPinOn(isPinSaved: Boolean) = OwnerPermissions.askPhoneSwitch(
        PhoneSwitchChange.SetRisky(RiskyAbilityId.UNLOCK_PIN, true), owner,
        saveFirst = { isPinSaved.also { events += "save pin" } },
        saveAndRecord = { events += "switch on" },
    )

    @Test fun theUnlockPinSwitchTurnsOnAfterTheFingerprintOnceThePinIsSaved() {
        askUnlockPinOn(isPinSaved = true)
        assertEquals(emptyList(), events)
        confirm()
        assertEquals(listOf("save pin", "switch on"), events)
    }

    @Test fun theUnlockPinSwitchStaysOffWhenThePinCannotBeSaved() {
        askUnlockPinOn(isPinSaved = false)
        confirm()
        assertEquals(listOf("save pin"), events)
    }

    @Test fun aRiskySwitchTurnsOffWithoutAFingerprint() {
        OwnerPermissions.askPhoneSwitch(
            PhoneSwitchChange.SetRisky(RiskyAbilityId.UNLOCK_PIN, false), owner,
            saveFirst = { true },
            saveAndRecord = { events += "switch off" },
        )
        assertEquals(listOf("switch off"), events)
    }

    private fun askToUseHealthTypes(types: Set<String>, chosen: MutableSet<String>) = OwnerPermissions.askToUseHealthTypes(
        types, owner,
        readChosen = { chosen.toSet() },
        saveChosen = {
            chosen.clear()
            chosen += it
            events += "save"
        },
        record = { events += "ability.on" },
        onApplied = { events += "applied" },
    )

    @Test fun healthTypesJoinTheChoiceOnlyAfterTheFingerprintAndAreRecorded() {
        val chosen = mutableSetOf("steps")
        askToUseHealthTypes(setOf("sleep", "weight"), chosen)
        assertEquals(setOf("steps"), chosen)
        assertEquals(emptyList(), events)
        confirm()
        assertEquals(setOf("steps", "sleep", "weight"), chosen)
        assertEquals(listOf("save", "ability.on", "applied"), events)
    }

    @Test fun noHealthTypesToUseAsksNothing() {
        confirm = { events += "no fingerprint was asked" }
        askToUseHealthTypes(emptySet(), mutableSetOf("steps"))
        confirm()
        assertEquals(listOf("no fingerprint was asked"), events)
    }

    private fun pattern(raw: String) = (SitePattern.parse(raw) as SitePatternResult.Valid).pattern

    @Test fun allowingABatchOfSitesAsksOneFingerprintAndSkipsAlreadyAllowed() {
        val github = pattern("api.github.com")
        val wiki = pattern("en.wikipedia.org")
        val pypi = pattern("pypi.org")
        var allowed = listOf(github)
        val blocked = listOf(pypi)
        var fingerprintAsks = 0
        var appliedCalls = 0
        var batched: List<SitePattern> = emptyList()

        val testOwner = object : OwnerConfirmation by owner {
            override fun askFingerprint(then: () -> Unit) {
                fingerprintAsks++
                confirm = then
            }
        }

        OwnerPermissions.askAllowSites(
            patterns = listOf(github, wiki, pypi, pattern("EN.wikipedia.org")),
            owner = testOwner,
            readAllowed = { allowed },
            readBlocked = { blocked },
            allow = {
                batched = it
                allowed = allowed + it
            },
            onApplied = { appliedCalls++ },
        )

        assertEquals(1, fingerprintAsks)
        assertEquals(0, appliedCalls)
        assertEquals(emptyList(), batched)

        confirm()
        assertEquals(listOf(wiki, pypi), batched)
        assertEquals(1, appliedCalls)
    }

    @Test fun allowingNothingNewAsksNoFingerprintAndStillFinishes() {
        val github = pattern("api.github.com")
        var fingerprintAsks = 0
        var appliedCalls = 0
        val testOwner = object : OwnerConfirmation by owner {
            override fun askFingerprint(then: () -> Unit) {
                fingerprintAsks++
                confirm = then
            }
        }

        OwnerPermissions.askAllowSites(
            patterns = emptyList(),
            owner = testOwner,
            readAllowed = { listOf(github) },
            readBlocked = { emptyList() },
            allow = { events += "unexpected" },
            onApplied = { appliedCalls++ },
        )
        OwnerPermissions.askAllowSites(
            patterns = listOf(github),
            owner = testOwner,
            readAllowed = { listOf(github) },
            readBlocked = { emptyList() },
            allow = { events += "unexpected" },
            onApplied = { appliedCalls++ },
        )

        assertEquals(0, fingerprintAsks)
        assertEquals(2, appliedCalls)
        assertEquals(emptyList(), events)
    }

    @Test fun allowingOneBlockedSiteAsksTheFingerprintBeforeAllowingIt() {
        val pypi = pattern("pypi.org")
        var fingerprintAsks = 0
        var appliedCalls = 0
        var batched: List<SitePattern> = emptyList()
        val testOwner = object : OwnerConfirmation by owner {
            override fun askFingerprint(then: () -> Unit) {
                fingerprintAsks++
                confirm = then
            }
        }

        OwnerPermissions.askAllowSites(
            patterns = listOf(pypi),
            owner = testOwner,
            readAllowed = { listOf(pypi) },
            readBlocked = { listOf(pypi) },
            allow = { batched = it },
            onApplied = { appliedCalls++ },
        )

        assertEquals(1, fingerprintAsks)
        assertEquals(emptyList(), batched)
        confirm()
        assertEquals(listOf(pypi), batched)
        assertEquals(1, appliedCalls)
    }
}
