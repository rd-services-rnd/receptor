package app.receptor.broker

import receptor.core.auth.Connection
import receptor.core.policy.AgentChange
import receptor.core.policy.AgentMode
import receptor.core.policy.AgentRecord
import receptor.core.policy.ModeText
import receptor.core.sandbox.SandboxSlot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class OwnerPermissionWritesNarrowingTest {
    @Test fun narrowingACodeRunningAgentKeepsItsSandboxAndStopsItsSlot() {
        val rig = NarrowingCases.buildRig(mapOf("agent" to AgentRecord.build(AgentMode.TRUSTED)), NarrowingSandbox.CURRENT, isSetupRunning = true)
        val sandbox = requireNotNull(rig.store.find("agent"))
        rig.narrowEach(rig.connections, AgentMode.READ_ONLY)
        assertEquals(AgentRecord.build(AgentMode.READ_ONLY), rig.records["agent"])
        assertNull(rig.store.find("agent"))
        assertEquals(sandbox, rig.store.findKept("agent"))
        assertEquals(listOf(sandbox), rig.stops)
        assertEquals(listOf("agent"), rig.cancels)
        assertEquals(emptySet(), rig.runningSetups)
        assertEquals(listOf("Agent agent: Trusted to Read only"), rig.audit)
    }

    @Test fun narrowingAnAgentWithNoCodeStillCancelsItsRunningSetup() {
        val rig = NarrowingCases.buildRig(mapOf("agent" to AgentRecord.build(AgentMode.CAREFUL)), NarrowingSandbox.NONE, isSetupRunning = true)
        rig.narrowEach(rig.connections, AgentMode.READ_ONLY)
        assertEquals(AgentRecord.build(AgentMode.READ_ONLY), rig.records["agent"])
        assertEquals(listOf("agent"), rig.cancels)
        assertEquals(emptySet(), rig.runningSetups)
    }

    @Test fun narrowingInternetFromAllowedSitesToOffClosesEgressAfterKeepingTheSandbox() {
        val rig = NarrowingCases.buildRig(mapOf("agent" to AgentRecord.build(AgentMode.AUTOPILOT)), NarrowingSandbox.CURRENT, isSetupRunning = false)
        rig.narrowEach(rig.connections, AgentMode.TRUSTED)
        assertEquals(AgentRecord.build(AgentMode.TRUSTED), rig.records["agent"])
        assertEquals(listOf("agent"), rig.egressCloses)
        assertEquals(ModeText.toModeSetDetail("Agent agent", AgentRecord.build(AgentMode.AUTOPILOT).view, AgentRecord.build(AgentMode.TRUSTED).view), rig.audit.single())
    }

    @Test fun aNarrowingThatChangesNothingWritesAndRecordsNothingButCancelsTheRunningSetup() {
        val rig = NarrowingCases.buildRig(mapOf("agent" to AgentRecord.build(AgentMode.READ_ONLY)), NarrowingSandbox.NONE, isSetupRunning = true)
        rig.narrowEach(rig.connections, AgentMode.BRAKE)
        assertEquals(emptyList(), rig.audit)
        assertEquals(listOf("agent"), rig.cancels)
        assertEquals(emptySet(), rig.runningSetups)
        assertEquals(false, rig.afterWrites > 0)
    }

    @Test fun anAgentRemovedBeforeTheNarrowingIsSkipped() {
        val rig = NarrowingCases.buildRig(mapOf("agent" to AgentRecord.build(AgentMode.TRUSTED)), NarrowingSandbox.CURRENT, isSetupRunning = false)
        val connections: List<Connection> = rig.connections
        rig.records.remove("agent")
        rig.narrowEach(connections, AgentMode.READ_ONLY)
        assertEquals(emptyList(), rig.audit)
        assertNull(rig.store.findKept("agent"))
    }

    @Test fun aSandboxKeptEarlierStaysKeptWhenTheAgentIsNarrowedAgain() {
        val rig = NarrowingCases.buildRig(mapOf("agent" to AgentRecord.build(AgentMode.CAREFUL)), NarrowingSandbox.KEPT, isSetupRunning = false)
        val kept = requireNotNull(rig.store.findKept("agent"))
        rig.narrowEach(rig.connections, AgentMode.READ_ONLY)
        assertEquals(kept, rig.store.findKept("agent"))
        assertNull(rig.store.find("agent"))
    }

    @Test fun backToCarefulKeepsEveryCodeRunningAgentsFilesAndRecordsEachChangeInOrder() {
        val rig = NarrowingCases.buildRig(NarrowingCases.starts, NarrowingSandbox.CURRENT, isSetupRunning = false)
        val assigned = NarrowingCases.starts.keys.mapNotNull { id -> rig.store.find(id)?.let { id to it } }.toMap()
        rig.narrowEach(rig.connections, AgentMode.BRAKE)
        assertEquals(assigned, assigned.keys.associateWith { requireNotNull(rig.store.findKept(it)) })
        assertEquals(emptyMap(), assigned.keys.mapNotNull { id -> rig.store.find(id)?.let { id to it } }.toMap())
        val changed = NarrowingCases.starts.filter { (_, start) -> AgentChange.NarrowTo(AgentMode.BRAKE).plan(start).isChange }
        assertEquals(NarrowingCases.starts.keys.toList(), rig.cancels)
        assertEquals(changed.map { (id, start) -> ModeText.toModeSetDetail("Agent $id", start.view, rig.records.getValue(id).view) }, rig.audit)
    }

    @Test fun theAfterWriteStepsRunOncePerNarrowedAgent() {
        val rig = NarrowingCases.buildRig(NarrowingCases.starts, NarrowingSandbox.CURRENT, isSetupRunning = false)
        val narrowed = NarrowingCases.starts.count { (_, start) -> AgentChange.NarrowTo(AgentMode.BRAKE).plan(start).isChange }
        rig.narrowEach(rig.connections, AgentMode.BRAKE)
        assertEquals(narrowed, rig.afterWrites)
    }

    @Test fun backToCarefulWritesOnlyTheAgentsItNarrowsAndCancelsEverySetup() {
        val records = linkedMapOf("trusted" to AgentRecord.build(AgentMode.TRUSTED), "careful" to AgentRecord.build(AgentMode.CAREFUL))
        val rig = NarrowingCases.buildRig(records, NarrowingSandbox.CURRENT, isSetupRunning = false)
        val sandbox = requireNotNull(rig.store.find("trusted"))
        rig.narrowEach(rig.connections, AgentMode.BRAKE)
        assertEquals(AgentRecord.build(AgentMode.CAREFUL), rig.records["trusted"])
        assertEquals(sandbox, rig.store.findKept("trusted"))
        assertNull(rig.store.findKept("careful"))
        assertEquals(listOf("Agent trusted: Trusted to Careful"), rig.audit)
        assertEquals(listOf("trusted", "careful"), rig.cancels)
        assertEquals(1, rig.afterWrites)
    }

    @Test fun aKeptSandboxIsReusedWithTheSameIdWhenTheAgentMovesBackUp() {
        val rig = NarrowingCases.buildRig(mapOf("agent" to AgentRecord.build(AgentMode.TRUSTED)), NarrowingSandbox.CURRENT, isSetupRunning = false)
        val sandbox = requireNotNull(rig.store.find("agent"))
        rig.narrowEach(rig.connections, AgentMode.READ_ONLY)
        assertEquals(sandbox, rig.assignments.buildTarget("agent", sandbox.slot))
    }

    @Test
    fun aBrakeThatLosesItsSaveToANewerWriteNarrowsTheNewerRecord() {
        val rig = NarrowingRig(mapOf("a" to AgentRecord.build(AgentMode.TRUSTED)), emptyMap())
        var isFirstAttempt = true
        rig.onSaveAttempt = { id ->
            if (isFirstAttempt) rig.records[id] = AgentRecord.build(AgentMode.FULL_ACCESS)
            isFirstAttempt = false
        }

        rig.narrowEach(rig.connections, AgentMode.BRAKE)

        assertEquals(AgentRecord.build(AgentMode.BRAKE), rig.records["a"])
        assertEquals(listOf(ModeText.toModeSetDetail("Agent a", AgentRecord.build(AgentMode.FULL_ACCESS).view, AgentRecord.build(AgentMode.BRAKE).view)), rig.audit)
    }

    @Test
    fun aBrakeThatKeepsFilesNarrowsTheNewerRecordAfterLosingItsSave() {
        val rig = NarrowingRig(mapOf("a" to AgentRecord.build(AgentMode.TRUSTED)), NarrowingCases.everySlotInstalled)
        rig.giveCurrentSandboxes()
        var isFirstAttempt = true
        rig.onSaveAttempt = { id ->
            if (isFirstAttempt) rig.records[id] = AgentRecord.build(AgentMode.AUTOPILOT)
            isFirstAttempt = false
        }

        rig.narrowEach(rig.connections, AgentMode.BRAKE)

        assertEquals(AgentRecord.build(AgentMode.BRAKE), rig.records["a"])
        assertEquals(SandboxSlot.OFFLINE1, rig.store.findKept("a")?.slot)
    }
}
