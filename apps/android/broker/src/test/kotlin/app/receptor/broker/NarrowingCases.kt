package app.receptor.broker

import receptor.core.cli.Outbound
import receptor.core.policy.AgentChange
import receptor.core.policy.AgentMode
import receptor.core.policy.AgentRecord
import receptor.core.sandbox.SandboxAssignment
import receptor.core.sandbox.SandboxSlot

enum class NarrowingSandbox { NONE, CURRENT, KEPT }

object NarrowingCases {
    val everySlotInstalled = SandboxSlot.entries.associateWith { 10001 + it.ordinal }
    val starts: Map<String, AgentRecord> = linkedMapOf<String, AgentRecord>().apply {
        AgentMode.entries.forEach { put(it.key, AgentRecord.build(it)) }
        put("custom_careful", AgentChange.SetAsking(Outbound.TEXTS, false).plan(AgentRecord.build(AgentMode.CAREFUL)).after)
        put("custom_trusted", AgentChange.SetAnyApp(false).plan(AgentRecord.build(AgentMode.TRUSTED)).after)
        put("custom_autopilot", AgentChange.SetAsking(Outbound.TEXTS, true).plan(AgentRecord.build(AgentMode.AUTOPILOT)).after)
        put("custom_full_access", AgentChange.SetAnyApp(false).plan(AgentRecord.build(AgentMode.FULL_ACCESS)).after)
    }
    val targets = listOf(AgentMode.READ_ONLY, AgentMode.BRAKE, AgentMode.TRUSTED)

    fun buildRig(
        records: Map<String, AgentRecord>,
        sandbox: NarrowingSandbox,
        isSetupRunning: Boolean,
        isFleet: Boolean = false,
    ): NarrowingRig {
        val rig = NarrowingRig(records, if (sandbox == NarrowingSandbox.NONE) emptyMap() else everySlotInstalled)
        when (sandbox) {
            NarrowingSandbox.NONE -> Unit
            NarrowingSandbox.CURRENT -> rig.giveCurrentSandboxes()
            NarrowingSandbox.KEPT -> if (isFleet) keepOnlyForAgentsWithoutCode(rig, records) else records.keys.forEach { keep(rig, it, SandboxSlot.OFFLINE1) }
        }
        if (isSetupRunning) rig.startSetups()
        return rig
    }

    private fun keepOnlyForAgentsWithoutCode(rig: NarrowingRig, records: Map<String, AgentRecord>) {
        rig.giveCurrentSandboxes()
        records.filter { !it.value.settings.code.runsCode }.keys.zip(listOf(SandboxSlot.ONLINE3, SandboxSlot.ONLINE4)).forEach { (id, slot) -> keep(rig, id, slot) }
    }

    private fun keep(rig: NarrowingRig, connectionId: String, slot: SandboxSlot) =
        rig.keepSandbox(connectionId, SandboxAssignment(slot, everySlotInstalled.getValue(slot), "kept-$connectionId"))
}
