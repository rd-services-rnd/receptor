package app.receptor.broker

import receptor.core.cli.Outbound
import receptor.core.expected.CaseTable
import receptor.core.expected.ExpectedText
import receptor.core.policy.AgentChange
import receptor.core.policy.AgentMode
import receptor.core.policy.AgentRecord
import receptor.core.policy.CodeAccess
import receptor.core.sandbox.SandboxAssignment
import receptor.core.sandbox.SandboxSlot
import kotlin.test.Test
import kotlin.test.assertEquals

class SignInModeMoveTest {
    private enum class Slots { FREE_INSTALLED, NOT_INSTALLED, OFFLINE_TAKEN, ONLINE_TAKEN, OWN_SANDBOX }

    private class Case(private val start: AgentRecord, private val mode: AgentMode, private val slots: Slots) : SignInFixture() {
        init {
            moveFiles = { from, to ->
                events += "move files ${from.slot.key} to ${to.slot.key}"
                true
            }
        }

        fun run(): String {
            records[NEW] = start
            arrange()
            moveToSignInMode(mode)
            val first = describe()
            if (!setups.canRetry(NEW)) return first
            freeTakenSlots()
            events += "retry ${setups.retry(NEW)}"
            return "$first\n${describe()}"
        }

        private fun arrange() {
            if (slots != Slots.NOT_INSTALLED) SandboxSlot.entries.forEach { installed[it] = 10000 + it.ordinal }
            when (slots) {
                Slots.OFFLINE_TAKEN -> take(SandboxSlot.entries.filter { !it.hasInternet }, AgentMode.TRUSTED)
                Slots.ONLINE_TAKEN -> take(SandboxSlot.entries.filter { it.hasInternet }, AgentMode.FULL_ACCESS)
                Slots.OWN_SANDBOX -> store.save(NEW, SandboxAssignment(SandboxSlot.OFFLINE1, 10000 + SandboxSlot.OFFLINE1.ordinal, "own"))
                Slots.FREE_INSTALLED, Slots.NOT_INSTALLED -> Unit
            }
        }

        private fun take(slotsToTake: List<SandboxSlot>, holder: AgentMode) = slotsToTake.forEach { slot ->
            records[slot.key] = AgentRecord.build(holder)
            store.save(slot.key, SandboxAssignment(slot, 10000 + slot.ordinal, slot.key))
        }

        private fun freeTakenSlots() = SandboxSlot.entries.forEach {
            records.remove(it.key)
            store.delete(it.key)
        }

        private fun describe(): String {
            val record = records.getValue(NEW)
            val settings = record.settings
            return buildString {
                append("record=${record.choice}/${settings.code.key}/${settings.internet.key}/act=${settings.canAct}/apps=${settings.canUseAnyApp}/asking=${settings.asking.map { it.name }.sorted()}")
                append("/every=${settings.asksEveryStep}/after=${settings.asksAfterReading}/risky=${settings.riskyAbilities.map { it.name }.sorted()}\n")
                append("current=${store.find(NEW)} kept=${store.findKept(NEW)}\n")
                append("progress=${setups.findProgress(NEW)} canRetry=${setups.canRetry(NEW)} running=${setups.isRunning(NEW)}\n")
                append("events=$events")
            }
        }
    }

    private val starts: Map<String, AgentRecord> = linkedMapOf<String, AgentRecord>().apply {
        AgentMode.entries.forEach { put(it.key, AgentRecord.build(it)) }
        put("custom_careful", AgentChange.SetAsking(Outbound.TEXTS, false).plan(AgentRecord.build(AgentMode.CAREFUL)).after)
        put("custom_trusted", AgentChange.SetAnyApp(false).plan(AgentRecord.build(AgentMode.TRUSTED)).after)
        put("custom_autopilot", AgentChange.SetAsking(Outbound.TEXTS, true).plan(AgentRecord.build(AgentMode.AUTOPILOT)).after)
        put("custom_full_access", AgentChange.SetAnyApp(false).plan(AgentRecord.build(AgentMode.FULL_ACCESS)).after)
    }

    @Test fun everyStartModeSlotStateKeepsTheOutputsOfTheSignInMove() {
        val table = CaseTable("start", "mode", "slots")
        starts.forEach { (name, start) ->
            AgentMode.entries.forEach { mode ->
                Slots.entries.forEach { slots -> table.add(Case(start, mode, slots).run(), name, mode.key, slots) }
            }
        }
        ExpectedText.requireMatch(this, "sign-in-moves.txt", table.render())
    }

    @Test fun aSignInMoveAsksNoOneAndNeverTouchesAnAgentThatAlreadyHasTheMode() {
        val case = Case(AgentRecord.build(AgentMode.TRUSTED), AgentMode.TRUSTED, Slots.FREE_INSTALLED)
        assertEquals(
            "record=Named(mode=TRUSTED)/${CodeAccess.OFFLINE.key}/off/act=true/apps=true/asking=[]/every=false/after=true/risky=[]\ncurrent=null kept=null\nprogress=null canRetry=false running=false\nevents=[]",
            case.run(),
        )
    }
}
