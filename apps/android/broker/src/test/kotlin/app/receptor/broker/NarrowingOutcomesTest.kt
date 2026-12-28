package app.receptor.broker

import receptor.core.policy.AgentMode
import kotlin.test.Test
import kotlin.test.assertEquals

class NarrowingOutcomesTest {
    private val setupStates = listOf(false, true)

    @Test fun eachStartNarrowedToEachModeKeepsItsAccessActivityAndConnectionsWhateverItsSandbox() {
        for (sandbox in NarrowingSandbox.entries) {
            for (isSetupRunning in setupStates) {
                val outcomes = NarrowingCases.starts.flatMap { (name, start) ->
                    NarrowingCases.targets.map { target ->
                        val rig = NarrowingCases.buildRig(mapOf(AGENT to start), sandbox, isSetupRunning)
                        rig.narrowEach(rig.connections, target)
                        assertEverySetupIsCancelled(rig)
                        assertEquals(rig.audit.size, rig.afterWrites)
                        describeOutcome(rig, AGENT, name, target)
                    }
                }
                assertEquals(OUTCOMES, outcomes.joinToString("\n"), "sandbox=$sandbox setup=$isSetupRunning")
            }
        }
    }

    @Test fun agentsNarrowedTogetherEachEndAsTheyWouldAlone() {
        val outcomesByCase = OUTCOMES.lines().associateBy { it.substringBefore(": ") }
        forEachFleet { rig, _, target, _ ->
            rig.records.keys.forEach { assertEquals(outcomesByCase.getValue("$it -> ${target.key}"), describeOutcome(rig, it, it, target)) }
            assertEverySetupIsCancelled(rig)
            assertEquals(rig.records.keys.filter { id -> rig.audit.any { it.startsWith("Agent $id: ") } }, rig.audit.map { it.removePrefix("Agent ").substringBefore(": ") })
            assertEquals(rig.records.keys.filter { it in rig.egressCloses }, rig.egressCloses)
            assertEquals(rig.audit.size, rig.afterWrites)
        }
    }

    @Test fun eachStartNarrowedToEachModeKeepsOrMovesItsSandbox() {
        for (isSetupRunning in setupStates) {
            val lines = NarrowingCases.starts.flatMap { (name, start) ->
                NarrowingCases.targets.flatMap { target ->
                    listOf(NarrowingSandbox.CURRENT, NarrowingSandbox.KEPT).map { sandbox ->
                        val rig = NarrowingCases.buildRig(mapOf(AGENT to start), sandbox, isSetupRunning)
                        rig.narrowEach(rig.connections, target)
                        "$name -> ${target.key} $sandbox: ${rig.describeSandboxes()}"
                    }
                }
            }
            assertEquals(SANDBOXES, lines.joinToString("\n"), "setup=$isSetupRunning")
        }
    }

    @Test fun agentsNarrowedTogetherKeepTheirSandboxesAndStopThemInTurn() {
        val lines = linkedSetOf<String>()
        forEachFleet { rig, order, target, sandbox ->
            if (sandbox != NarrowingSandbox.NONE) lines += "$order -> ${target.key} $sandbox: ${rig.describeSandboxes()}"
        }
        assertEquals(FLEET_SANDBOXES, lines.joinToString("\n"))
    }

    @Test fun withNoSandboxAppsNarrowingTouchesNoSandbox() {
        forEachFleet { rig, _, _, sandbox ->
            if (sandbox == NarrowingSandbox.NONE) assertEquals("current none; kept none; stopping none; stopped none", rig.describeSandboxes())
        }
    }

    private fun forEachFleet(check: (rig: NarrowingRig, order: String, target: AgentMode, sandbox: NarrowingSandbox) -> Unit) {
        val orders = mapOf("in order" to NarrowingCases.starts, "reversed" to NarrowingCases.starts.entries.reversed().associate { it.key to it.value })
        orders.forEach { (order, records) ->
            NarrowingCases.targets.forEach { target ->
                NarrowingSandbox.entries.forEach { sandbox ->
                    setupStates.forEach { isSetupRunning ->
                        val rig = NarrowingCases.buildRig(records, sandbox, isSetupRunning, isFleet = true)
                        rig.narrowEach(rig.connections, target)
                        check(rig, order, target, sandbox)
                    }
                }
            }
        }
    }

    private fun assertEverySetupIsCancelled(rig: NarrowingRig) {
        assertEquals(rig.records.keys.toList(), rig.cancels)
        assertEquals(emptySet(), rig.runningSetups)
    }

    private fun describeOutcome(rig: NarrowingRig, connectionId: String, name: String, target: AgentMode): String {
        val activity = rig.audit.filter { it.startsWith("Agent $connectionId: ") }.joinToString { it.substringAfter(": ") }.ifEmpty { "nothing" }
        val connections = if (connectionId in rig.egressCloses) "closes its connections" else "keeps its connections"
        return "$name -> ${target.key}: ${rig.describeAccess(connectionId)}; Activity: $activity; $connections"
    }

    private companion object {
        const val AGENT = "agent"
        val OUTCOMES = """
            ask_me_first -> read_only: Custom stored as custom, asks every step, asks before everything, asks after reading, code none, internet off; Activity: Ask me first to Custom; keeps its connections
            ask_me_first -> careful: Ask me first stored as ask_me_first, acts, asks every step, asks before everything, asks after reading, code none, internet off; Activity: nothing; keeps its connections
            ask_me_first -> trusted: Ask me first stored as ask_me_first, acts, asks every step, asks before everything, asks after reading, code none, internet off; Activity: nothing; keeps its connections
            read_only -> read_only: Read only stored as read_only, asks before everything, asks after reading, code none, internet off; Activity: nothing; keeps its connections
            read_only -> careful: Read only stored as read_only, asks before everything, asks after reading, code none, internet off; Activity: nothing; keeps its connections
            read_only -> trusted: Read only stored as read_only, asks before everything, asks after reading, code none, internet off; Activity: nothing; keeps its connections
            careful -> read_only: Read only stored as read_only, asks before everything, asks after reading, code none, internet off; Activity: Careful to Read only; keeps its connections
            careful -> careful: Careful stored as careful, acts, asks before everything, asks after reading, code none, internet off; Activity: nothing; keeps its connections
            careful -> trusted: Careful stored as careful, acts, asks before everything, asks after reading, code none, internet off; Activity: nothing; keeps its connections
            trusted -> read_only: Read only stored as read_only, asks before everything, asks after reading, code none, internet off; Activity: Trusted to Read only; keeps its connections
            trusted -> careful: Careful stored as careful, acts, asks before everything, asks after reading, code none, internet off; Activity: Trusted to Careful; keeps its connections
            trusted -> trusted: Trusted stored as trusted, acts, any app, asks before nothing, asks after reading, code offline, internet off; Activity: nothing; keeps its connections
            autopilot -> read_only: Read only stored as read_only, asks before everything, asks after reading, code none, internet off; Activity: Autopilot to Read only; closes its connections
            autopilot -> careful: Careful stored as careful, acts, asks before everything, asks after reading, code none, internet off; Activity: Autopilot to Careful; closes its connections
            autopilot -> trusted: Trusted stored as trusted, acts, any app, asks before nothing, asks after reading, code offline, internet off; Activity: Autopilot to Trusted; closes its connections
            full_access -> read_only: Read only stored as read_only, asks before everything, asks after reading, code none, internet off; Activity: Full access to Read only; closes its connections
            full_access -> careful: Careful stored as careful, acts, asks before everything, asks after reading, code none, internet off; Activity: Full access to Careful; closes its connections
            full_access -> trusted: Trusted stored as trusted, acts, any app, asks before nothing, asks after reading, code offline, internet off; Activity: Full access to Trusted; closes its connections
            custom_careful -> read_only: Read only stored as read_only, asks before everything, asks after reading, code none, internet off; Activity: Custom to Read only; keeps its connections
            custom_careful -> careful: Careful stored as careful, acts, asks before everything, asks after reading, code none, internet off; Activity: Custom to Careful; keeps its connections
            custom_careful -> trusted: Custom stored as custom, acts, asks before calls and answers and shares and webhooks and changes, asks after reading, code none, internet off; Activity: nothing; keeps its connections
            custom_trusted -> read_only: Read only stored as read_only, asks before everything, asks after reading, code none, internet off; Activity: Custom to Read only; keeps its connections
            custom_trusted -> careful: Careful stored as careful, acts, asks before everything, asks after reading, code none, internet off; Activity: Custom to Careful; keeps its connections
            custom_trusted -> trusted: Custom stored as custom, acts, asks before nothing, asks after reading, code offline, internet off; Activity: nothing; keeps its connections
            custom_autopilot -> read_only: Read only stored as read_only, asks before everything, asks after reading, code none, internet off; Activity: Custom to Read only; closes its connections
            custom_autopilot -> careful: Careful stored as careful, acts, asks before everything, asks after reading, code none, internet off; Activity: Custom to Careful; closes its connections
            custom_autopilot -> trusted: Custom stored as custom, acts, any app, asks before texts, asks after reading, code offline, internet off; Activity: Custom to Custom; closes its connections
            custom_full_access -> read_only: Read only stored as read_only, asks before everything, asks after reading, code none, internet off; Activity: Custom to Read only; closes its connections
            custom_full_access -> careful: Careful stored as careful, acts, asks before everything, asks after reading, code none, internet off; Activity: Custom to Careful; closes its connections
            custom_full_access -> trusted: Custom stored as custom, acts, asks before nothing, asks after reading, code offline, internet off; Activity: Custom to Custom; closes its connections
        """.trimIndent()
        val SANDBOXES = """
            ask_me_first -> read_only CURRENT: current none; kept none; stopping none; stopped none
            ask_me_first -> read_only KEPT: current none; kept agent offline1#kept-agent@10001; stopping offline1#kept-agent@10001; stopped offline1#kept-agent@10001
            ask_me_first -> careful CURRENT: current none; kept none; stopping none; stopped none
            ask_me_first -> careful KEPT: current none; kept agent offline1#kept-agent@10001; stopping offline1#kept-agent@10001; stopped none
            ask_me_first -> trusted CURRENT: current none; kept none; stopping none; stopped none
            ask_me_first -> trusted KEPT: current none; kept agent offline1#kept-agent@10001; stopping offline1#kept-agent@10001; stopped none
            read_only -> read_only CURRENT: current none; kept none; stopping none; stopped none
            read_only -> read_only KEPT: current none; kept agent offline1#kept-agent@10001; stopping offline1#kept-agent@10001; stopped none
            read_only -> careful CURRENT: current none; kept none; stopping none; stopped none
            read_only -> careful KEPT: current none; kept agent offline1#kept-agent@10001; stopping offline1#kept-agent@10001; stopped none
            read_only -> trusted CURRENT: current none; kept none; stopping none; stopped none
            read_only -> trusted KEPT: current none; kept agent offline1#kept-agent@10001; stopping offline1#kept-agent@10001; stopped none
            careful -> read_only CURRENT: current none; kept none; stopping none; stopped none
            careful -> read_only KEPT: current none; kept agent offline1#kept-agent@10001; stopping offline1#kept-agent@10001; stopped offline1#kept-agent@10001
            careful -> careful CURRENT: current none; kept none; stopping none; stopped none
            careful -> careful KEPT: current none; kept agent offline1#kept-agent@10001; stopping offline1#kept-agent@10001; stopped none
            careful -> trusted CURRENT: current none; kept none; stopping none; stopped none
            careful -> trusted KEPT: current none; kept agent offline1#kept-agent@10001; stopping offline1#kept-agent@10001; stopped none
            trusted -> read_only CURRENT: current none; kept agent offline1#1@10001; stopping offline1#1@10001; stopped offline1#1@10001
            trusted -> read_only KEPT: current none; kept agent offline1#kept-agent@10001; stopping offline1#kept-agent@10001; stopped offline1#kept-agent@10001
            trusted -> careful CURRENT: current none; kept agent offline1#1@10001; stopping offline1#1@10001; stopped offline1#1@10001
            trusted -> careful KEPT: current none; kept agent offline1#kept-agent@10001; stopping offline1#kept-agent@10001; stopped offline1#kept-agent@10001
            trusted -> trusted CURRENT: current agent offline1#1@10001; kept none; stopping none; stopped none
            trusted -> trusted KEPT: current none; kept agent offline1#kept-agent@10001; stopping offline1#kept-agent@10001; stopped none
            autopilot -> read_only CURRENT: current none; kept agent offline1#1@10001; stopping offline1#1@10001; stopped offline1#1@10001
            autopilot -> read_only KEPT: current none; kept agent offline1#kept-agent@10001; stopping offline1#kept-agent@10001; stopped offline1#kept-agent@10001
            autopilot -> careful CURRENT: current none; kept agent offline1#1@10001; stopping offline1#1@10001; stopped offline1#1@10001
            autopilot -> careful KEPT: current none; kept agent offline1#kept-agent@10001; stopping offline1#kept-agent@10001; stopped offline1#kept-agent@10001
            autopilot -> trusted CURRENT: current agent offline2#2@10002; kept agent offline1#1@10001; stopping offline1#1@10001; stopped offline1#1@10001
            autopilot -> trusted KEPT: current agent offline2#1@10002; kept agent offline1#kept-agent@10001; stopping offline1#kept-agent@10001; stopped offline1#kept-agent@10001
            full_access -> read_only CURRENT: current none; kept agent online1#1@10005; stopping online1#1@10005; stopped online1#1@10005
            full_access -> read_only KEPT: current none; kept agent offline1#kept-agent@10001; stopping offline1#kept-agent@10001; stopped offline1#kept-agent@10001
            full_access -> careful CURRENT: current none; kept agent online1#1@10005; stopping online1#1@10005; stopped online1#1@10005
            full_access -> careful KEPT: current none; kept agent offline1#kept-agent@10001; stopping offline1#kept-agent@10001; stopped offline1#kept-agent@10001
            full_access -> trusted CURRENT: current agent offline1#2@10001; kept agent online1#1@10005; stopping online1#1@10005; stopped online1#1@10005
            full_access -> trusted KEPT: current agent offline2#1@10002; kept agent offline1#kept-agent@10001; stopping offline1#kept-agent@10001; stopped offline1#kept-agent@10001
            custom_careful -> read_only CURRENT: current none; kept none; stopping none; stopped none
            custom_careful -> read_only KEPT: current none; kept agent offline1#kept-agent@10001; stopping offline1#kept-agent@10001; stopped offline1#kept-agent@10001
            custom_careful -> careful CURRENT: current none; kept none; stopping none; stopped none
            custom_careful -> careful KEPT: current none; kept agent offline1#kept-agent@10001; stopping offline1#kept-agent@10001; stopped offline1#kept-agent@10001
            custom_careful -> trusted CURRENT: current none; kept none; stopping none; stopped none
            custom_careful -> trusted KEPT: current none; kept agent offline1#kept-agent@10001; stopping offline1#kept-agent@10001; stopped none
            custom_trusted -> read_only CURRENT: current none; kept agent offline1#1@10001; stopping offline1#1@10001; stopped offline1#1@10001
            custom_trusted -> read_only KEPT: current none; kept agent offline1#kept-agent@10001; stopping offline1#kept-agent@10001; stopped offline1#kept-agent@10001
            custom_trusted -> careful CURRENT: current none; kept agent offline1#1@10001; stopping offline1#1@10001; stopped offline1#1@10001
            custom_trusted -> careful KEPT: current none; kept agent offline1#kept-agent@10001; stopping offline1#kept-agent@10001; stopped offline1#kept-agent@10001
            custom_trusted -> trusted CURRENT: current agent offline1#1@10001; kept none; stopping none; stopped none
            custom_trusted -> trusted KEPT: current none; kept agent offline1#kept-agent@10001; stopping offline1#kept-agent@10001; stopped none
            custom_autopilot -> read_only CURRENT: current none; kept agent offline1#1@10001; stopping offline1#1@10001; stopped offline1#1@10001
            custom_autopilot -> read_only KEPT: current none; kept agent offline1#kept-agent@10001; stopping offline1#kept-agent@10001; stopped offline1#kept-agent@10001
            custom_autopilot -> careful CURRENT: current none; kept agent offline1#1@10001; stopping offline1#1@10001; stopped offline1#1@10001
            custom_autopilot -> careful KEPT: current none; kept agent offline1#kept-agent@10001; stopping offline1#kept-agent@10001; stopped offline1#kept-agent@10001
            custom_autopilot -> trusted CURRENT: current agent offline2#2@10002; kept agent offline1#1@10001; stopping offline1#1@10001; stopped offline1#1@10001
            custom_autopilot -> trusted KEPT: current agent offline2#1@10002; kept agent offline1#kept-agent@10001; stopping offline1#kept-agent@10001; stopped offline1#kept-agent@10001
            custom_full_access -> read_only CURRENT: current none; kept agent online1#1@10005; stopping online1#1@10005; stopped online1#1@10005
            custom_full_access -> read_only KEPT: current none; kept agent offline1#kept-agent@10001; stopping offline1#kept-agent@10001; stopped offline1#kept-agent@10001
            custom_full_access -> careful CURRENT: current none; kept agent online1#1@10005; stopping online1#1@10005; stopped online1#1@10005
            custom_full_access -> careful KEPT: current none; kept agent offline1#kept-agent@10001; stopping offline1#kept-agent@10001; stopped offline1#kept-agent@10001
            custom_full_access -> trusted CURRENT: current agent offline1#2@10001; kept agent online1#1@10005; stopping online1#1@10005; stopped online1#1@10005
            custom_full_access -> trusted KEPT: current agent offline2#1@10002; kept agent offline1#kept-agent@10001; stopping offline1#kept-agent@10001; stopped offline1#kept-agent@10001
        """.trimIndent()
        val FLEET_SANDBOXES = """
            in order -> read_only CURRENT: current none; kept trusted offline1#1@10001, autopilot offline2#2@10002, full_access online1#3@10005, custom_trusted offline3#4@10003, custom_autopilot offline4#5@10004, custom_full_access online2#6@10006; stopping offline1#1@10001, offline2#2@10002, offline3#4@10003, offline4#5@10004, online1#3@10005, online2#6@10006; stopped offline1#1@10001, offline2#2@10002, online1#3@10005, offline3#4@10003, offline4#5@10004, online2#6@10006
            in order -> read_only KEPT: current none; kept ask_me_first online3#kept-ask_me_first@10007, read_only online4#kept-read_only@10008, trusted offline1#1@10001, autopilot offline2#2@10002, full_access online1#3@10005, custom_trusted offline3#4@10003, custom_autopilot offline4#5@10004, custom_full_access online2#6@10006; stopping offline1#1@10001, offline2#2@10002, offline3#4@10003, offline4#5@10004, online1#3@10005, online2#6@10006, online3#kept-ask_me_first@10007, online4#kept-read_only@10008; stopped online3#kept-ask_me_first@10007, online4#kept-read_only@10008, offline1#1@10001, offline2#2@10002, online1#3@10005, offline3#4@10003, offline4#5@10004, online2#6@10006
            in order -> careful CURRENT: current none; kept trusted offline1#1@10001, autopilot offline2#2@10002, full_access online1#3@10005, custom_trusted offline3#4@10003, custom_autopilot offline4#5@10004, custom_full_access online2#6@10006; stopping offline1#1@10001, offline2#2@10002, offline3#4@10003, offline4#5@10004, online1#3@10005, online2#6@10006; stopped offline1#1@10001, offline2#2@10002, online1#3@10005, offline3#4@10003, offline4#5@10004, online2#6@10006
            in order -> careful KEPT: current none; kept ask_me_first online3#kept-ask_me_first@10007, read_only online4#kept-read_only@10008, trusted offline1#1@10001, autopilot offline2#2@10002, full_access online1#3@10005, custom_trusted offline3#4@10003, custom_autopilot offline4#5@10004, custom_full_access online2#6@10006; stopping offline1#1@10001, offline2#2@10002, offline3#4@10003, offline4#5@10004, online1#3@10005, online2#6@10006, online3#kept-ask_me_first@10007, online4#kept-read_only@10008; stopped offline1#1@10001, online3#kept-ask_me_first@10007, online4#kept-read_only@10008, offline2#2@10002, online1#3@10005, offline3#4@10003, offline4#5@10004, online2#6@10006
            in order -> trusted CURRENT: current trusted offline1#1@10001, custom_trusted offline3#4@10003; kept autopilot offline2#2@10002, full_access online1#3@10005, custom_autopilot offline4#5@10004, custom_full_access online2#6@10006; stopping offline2#2@10002, offline4#5@10004, online1#3@10005, online2#6@10006; stopped offline2#2@10002, online1#3@10005, offline4#5@10004, online2#6@10006
            in order -> trusted KEPT: current trusted offline1#1@10001, custom_trusted offline3#4@10003; kept ask_me_first online3#kept-ask_me_first@10007, read_only online4#kept-read_only@10008, autopilot offline2#2@10002, full_access online1#3@10005, custom_autopilot offline4#5@10004, custom_full_access online2#6@10006; stopping offline2#2@10002, offline4#5@10004, online1#3@10005, online2#6@10006, online3#kept-ask_me_first@10007, online4#kept-read_only@10008; stopped offline2#2@10002, online3#kept-ask_me_first@10007, online4#kept-read_only@10008, online1#3@10005, offline4#5@10004, online2#6@10006
            reversed -> read_only CURRENT: current none; kept custom_full_access online1#1@10005, custom_autopilot offline1#2@10001, custom_trusted offline2#3@10002, full_access online2#4@10006, autopilot offline3#5@10003, trusted offline4#6@10004; stopping offline1#2@10001, offline2#3@10002, offline3#5@10003, offline4#6@10004, online1#1@10005, online2#4@10006; stopped online1#1@10005, offline1#2@10001, offline2#3@10002, online2#4@10006, offline3#5@10003, offline4#6@10004
            reversed -> read_only KEPT: current none; kept custom_full_access online1#1@10005, custom_autopilot offline1#2@10001, custom_trusted offline2#3@10002, custom_careful online3#kept-custom_careful@10007, full_access online2#4@10006, autopilot offline3#5@10003, trusted offline4#6@10004, careful online4#kept-careful@10008; stopping offline1#2@10001, offline2#3@10002, offline3#5@10003, offline4#6@10004, online1#1@10005, online2#4@10006, online3#kept-custom_careful@10007, online4#kept-careful@10008; stopped online1#1@10005, online3#kept-custom_careful@10007, online4#kept-careful@10008, offline1#2@10001, offline2#3@10002, online2#4@10006, offline3#5@10003, offline4#6@10004
            reversed -> careful CURRENT: current none; kept custom_full_access online1#1@10005, custom_autopilot offline1#2@10001, custom_trusted offline2#3@10002, full_access online2#4@10006, autopilot offline3#5@10003, trusted offline4#6@10004; stopping offline1#2@10001, offline2#3@10002, offline3#5@10003, offline4#6@10004, online1#1@10005, online2#4@10006; stopped online1#1@10005, offline1#2@10001, offline2#3@10002, online2#4@10006, offline3#5@10003, offline4#6@10004
            reversed -> careful KEPT: current none; kept custom_full_access online1#1@10005, custom_autopilot offline1#2@10001, custom_trusted offline2#3@10002, custom_careful online3#kept-custom_careful@10007, full_access online2#4@10006, autopilot offline3#5@10003, trusted offline4#6@10004, careful online4#kept-careful@10008; stopping offline1#2@10001, offline2#3@10002, offline3#5@10003, offline4#6@10004, online1#1@10005, online2#4@10006, online3#kept-custom_careful@10007, online4#kept-careful@10008; stopped online1#1@10005, online3#kept-custom_careful@10007, online4#kept-careful@10008, offline1#2@10001, offline2#3@10002, online2#4@10006, offline3#5@10003, offline4#6@10004
            reversed -> trusted CURRENT: current custom_trusted offline2#3@10002, trusted offline4#6@10004; kept custom_full_access online1#1@10005, custom_autopilot offline1#2@10001, full_access online2#4@10006, autopilot offline3#5@10003; stopping offline1#2@10001, offline3#5@10003, online1#1@10005, online2#4@10006; stopped online1#1@10005, offline1#2@10001, online2#4@10006, offline3#5@10003
            reversed -> trusted KEPT: current custom_trusted offline2#3@10002, trusted offline4#6@10004; kept custom_full_access online1#1@10005, custom_autopilot offline1#2@10001, custom_careful online3#kept-custom_careful@10007, full_access online2#4@10006, autopilot offline3#5@10003, careful online4#kept-careful@10008; stopping offline1#2@10001, offline3#5@10003, online1#1@10005, online2#4@10006, online3#kept-custom_careful@10007, online4#kept-careful@10008; stopped online1#1@10005, online3#kept-custom_careful@10007, online4#kept-careful@10008, offline1#2@10001, online2#4@10006, offline3#5@10003
        """.trimIndent()
    }
}
