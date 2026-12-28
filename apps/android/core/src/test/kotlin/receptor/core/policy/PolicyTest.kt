package receptor.core.policy

import receptor.core.cli.Reason
import receptor.core.cli.Reasons
import kotlinx.coroutines.test.runTest
import receptor.core.Clock
import receptor.core.approval.AskLimit
import receptor.core.Exit
import receptor.core.cli.Args
import receptor.core.cli.Call
import receptor.core.cli.Caller
import receptor.core.cli.Command
import receptor.core.cli.CommandFailure
import receptor.core.cli.CommandRegistry
import receptor.core.cli.FakeIo
import receptor.core.cli.Outbound
import receptor.core.cli.PausedText
import receptor.core.cli.Tier
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PolicyTest {
    private var now = 0L
    private val asked = mutableListOf<ConfirmRequest>()
    private var answer = Answer.APPROVED
    private var onAsk: () -> Unit = {}
    private val sessions = Sessions(Clock { now })
    private val asking = mutableMapOf<Outbound, Boolean>()
    private val unasked = mutableListOf<Outbound>()
    private val paused = mutableSetOf<String>()
    private var abilityOff = false
    private var c1 = AgentMode.TRUSTED.settings
    private val agents = mutableMapOf<String, AgentSettings>()
    private val settings = object : Settings {
        override fun isAgentPaused(connectionId: String) = connectionId in paused
        override fun findAgent(connectionId: String): AgentSettings? =
            if (connectionId == "c1") c1.copy(asking = Outbound.entries.filter { asking[it] ?: true }.toSet()) else agents[connectionId]
        override fun ability(call: Call): CommandFailure? =
            if (abilityOff) receptor.core.cli.Reasons.fail(Reason.ABILITY_OFF, "Location is off.") else null
        override fun prepareUnaskedNotice(call: Call, kind: Outbound): () -> Unit = {}.also { unasked += kind }
        override val ownerName = "Sam"
    }
    private val policy = Policy({ asked += it; onAsk(); answer }, sessions, settings, Clock { now })

    private fun call(tier: Tier, outbound: Outbound? = Outbound.TEXTS, conn: String = "c1",
                     args: List<String> = listOf("--to", "+61 400", "it's me"), approved: MutableSet<String>? = null,
                     shellNeed: String? = null, clientName: String = "Claude", alwaysAsks: Boolean = false, refusal: CommandFailure? = null,
                     findState: () -> String? = { null }, onDescribe: () -> Unit = {}): Call {
        val cmd = object : Command() {
            override val name = "x"
            override val summary = ""
            override val tier = tier
            override fun describe(call: Call) = super.describe(call).also { onDescribe() }
            override fun outbound(call: Call) = outbound
            override fun alwaysAsks(call: Call) = alwaysAsks
            override fun findRefusalBeforeAsking(call: Call) = refusal
            override fun findApprovedState(call: Call) = findState()
            override fun findShellNeed(call: Call) = shellNeed
            override suspend fun run(call: Call) = 0
        }
        return Call(cmd, Args.parse(listOf("arg"), cmd.allOptions()), Caller(conn, clientName, "g", preApproved = approved), FakeIo(), args, {})
    }

    @Test fun `answering a batch leaves reads made during its description unseen`() = runTest {
        for (reply in listOf(Answer.APPROVED, Answer.DECLINED)) {
            sessions.clear()
            answer = reply
            val batch = call(Tier.METADATA) { sessions.markUntrusted("c1", "messages") }
            val refusal = policy.askBatch(batch, listOf(call(Tier.OUTBOUND)))
            assertEquals(if (reply == Answer.APPROVED) null else "declined", refusal?.reason)
            assertNull(asked.last().provenance)
            assertTrue(sessions.of("c1").tainted)
        }
    }

    @Test fun `a running job warning has no age from an acknowledged read`() = runTest {
        sessions.markUntrusted("c1", "messages")
        assertNull(policy.admit(call(Tier.OUTBOUND)))
        now += 5 * 60_000L
        sessions.markJobRunning("c1", "job", receptor.core.wire.buildFrontInstance("first1"))
        assertNull(policy.admit(call(Tier.OUTBOUND)))
        assertEquals(Taint.RunningJob.buildWarning("Claude"), asked.last().provenance)
    }

    @Test fun anAgentThatRunsNoCodeIsRefusedACommandThatNeedsTheShellBeforeAnythingIsAsked() = runTest {
        c1 = AgentMode.CAREFUL.settings
        val refused = policy.admit(call(Tier.OUTBOUND, shellNeed = "`receptor trigger add --run`"))
        assertEquals(listOf<Any?>(Exit.DENIED, "no-shell", "`receptor trigger add --run` can't be used here."), listOf(refused?.code, refused?.reason, refused?.message))
        assertEquals(emptyList(), asked)
        assertNull(policy.admit(call(Tier.ACT, outbound = null)))
        c1 = AgentMode.TRUSTED.settings
        assertNull(policy.admit(call(Tier.ACT, outbound = null, shellNeed = "`receptor trigger add --run`")))
    }

    @Test fun aPausedCallerCanRunHelpAndStatusButCannotReadOrSend() = runTest {
        val commands = CommandRegistry({}, policy)
        val ran = mutableListOf<Pair<String, String>>()
        for ((verb, access) in listOf("loc fix" to Tier.READ, "sms send" to Tier.OUTBOUND, "skill" to Tier.METADATA, AgentStatus.COMMAND to Tier.METADATA)) {
            commands.add(object : Command() {
                override val name = verb
                override val summary = ""
                override val tier = access
                override suspend fun run(call: Call): Int {
                    ran += call.caller.connectionId to name
                    return Exit.OK
                }
            })
        }
        paused += "c1"
        agents["c2"] = AgentMode.TRUSTED.settings
        val claude = Caller("c1", "Claude", "g1")
        val gemini = Caller("c2", "Gemini", "g2")
        for (verb in listOf("loc fix", "sms send", "skill")) {
            var reason: String? = null
            val argv = verb.split(' ')
            assertEquals(Exit.UNAVAILABLE, commands.dispatch(argv, claude, FakeIo()) { _, _, failure -> reason = failure?.reason })
            assertEquals("paused", reason)
            assertEquals(Exit.OK, commands.dispatch(argv, gemini, FakeIo()))
        }
        assertEquals(Exit.OK, commands.dispatch(listOf("help"), claude, FakeIo()))
        assertEquals(Exit.OK, commands.dispatch(listOf(AgentStatus.COMMAND), claude, FakeIo()))
        assertEquals(listOf("c2" to "loc fix", "c2" to "sms send", "c2" to "skill", "c1" to AgentStatus.COMMAND), ran)
    }

    @Test fun readingAndActingDontAsk() = runTest {
        assertNull(policy.admit(call(Tier.METADATA)))
        assertNull(policy.admit(call(Tier.READ)))
        assertNull(policy.admit(call(Tier.ACT)))
        sessions.markUntrusted("c1", "notification text")
        assertNull(policy.admit(call(Tier.ACT)))
        assertTrue(asked.isEmpty())
    }

    @Test fun abilityOffRefusesReads() = runTest {
        abilityOff = true
        assertEquals("ability-off", policy.admit(call(Tier.READ))?.reason)
    }

    @Test fun outboundAsksByDefault() = runTest {
        policy.admit(call(Tier.OUTBOUND)); policy.admit(call(Tier.OUTBOUND))
        assertEquals(2, asked.size)
        assertTrue(asked.all { it.kind == RequestKind.OUTBOUND })
        assertEquals("receptor x --to '+61 400' 'it'\\''s me'", asked.last().action)
        answer = Answer.DECLINED
        val refused = policy.admit(call(Tier.OUTBOUND))
        assertEquals(Exit.DENIED, refused?.code)
        assertEquals("declined", refused?.reason)
        answer = Answer.NO_ANSWER
        assertEquals(Exit.RETRY_LATER, policy.admit(call(Tier.OUTBOUND))?.code)
    }

    @Test fun askingOffRunsAndAnnounces() = runTest {
        asking[Outbound.TEXTS] = false
        assertNull(policy.admit(call(Tier.OUTBOUND)))
        assertTrue(asked.isEmpty())
        assertEquals(listOf(Outbound.TEXTS), unasked)
        policy.admit(call(Tier.OUTBOUND, outbound = Outbound.CALLS))
        assertEquals(1, asked.size)
    }

    @Test fun approvingOutboundRequestsLeavesAskingSettingsAsTheyWere() = runTest {
        asking[Outbound.TEXTS] = true
        asking[Outbound.CALLS] = false
        val before = asking.toMap()
        val text = call(Tier.OUTBOUND)
        assertNull(policy.admit(text))
        assertEquals(before, asking)

        assertNull(policy.askBatch(call(Tier.ACT), listOf(text, text)))
        assertEquals(before, asking)

        assertNull(policy.admit(text))
        assertEquals(3, asked.size)
        assertTrue(unasked.isEmpty())
    }

    @Test fun somethingThatAlwaysAsksIgnoresAsking() = runTest {
        asking.keys.toList().forEach { asking[it] = false }
        assertNull(policy.admit(call(Tier.OUTBOUND, outbound = null)))
        assertEquals(RequestKind.ALWAYS, asked.single().kind)
    }

    @Test fun aSendThatAlwaysAsksIsStillShownAsLeavingThePhone() = runTest {
        asking[Outbound.WEBHOOKS] = false
        val send = call(Tier.OUTBOUND, outbound = Outbound.WEBHOOKS, alwaysAsks = true)
        assertNull(policy.admit(send))
        assertNull(policy.askBatch(call(Tier.METADATA), listOf(send)))
        assertEquals(listOf(RequestKind.OUTBOUND, RequestKind.OUTBOUND), asked.map { it.kind })
        assertEquals(emptyList(), unasked)
    }

    @Test fun aSendTheCommandRefusesIsNeverAskedAbout() = runTest {
        val refusal = Reasons.fail(Reason.NEVER, "blocked")
        val send = call(Tier.OUTBOUND, outbound = Outbound.WEBHOOKS, refusal = refusal)
        assertEquals(refusal, policy.admit(send))
        assertNull(policy.askBatch(call(Tier.METADATA), listOf(send)))
        assertEquals(emptyList(), asked)
    }

    @Test fun warningAfterOtherPeoplesTextUntilAnswered() = runTest {
        sessions.markUntrusted("c1", "notification text")
        policy.admit(call(Tier.OUTBOUND))
        assertNotNull(asked.last().provenance)
        policy.admit(call(Tier.OUTBOUND))
        assertNull(asked.last().provenance)
    }

    @Test fun threeMissesPauseAsking() = runTest {
        answer = Answer.DECLINED
        repeat(3) { policy.admit(call(Tier.OUTBOUND)) }
        assertEquals(3, asked.size)
        assertEquals("asking-paused", policy.admit(call(Tier.OUTBOUND))?.reason)
        assertEquals(3, asked.size)
        now += AskLimit.WINDOW_MS + 1
        policy.admit(call(Tier.OUTBOUND))
        assertEquals(4, asked.size)
    }

    @Test fun aPinRequestAsksThroughItsOwnPromptAndCountsTowardsTheMissesPause() = runTest {
        val pinAsks = mutableListOf<ConfirmRequest>()
        sessions.markUntrusted("c1", "screen text")
        val declined = policy.admitPinUse(call(Tier.ACT, outbound = null)) { pinAsks += it; Answer.DECLINED }
        assertEquals("declined", declined?.reason)
        assertEquals(RequestKind.STEP, pinAsks.single().kind)
        assertNotNull(pinAsks.single().provenance)
        assertTrue(asked.isEmpty())
        answer = Answer.DECLINED
        repeat(2) { policy.admit(call(Tier.OUTBOUND)) }
        assertEquals("asking-paused", policy.admitPinUse(call(Tier.ACT, outbound = null)) { pinAsks += it; Answer.APPROVED }?.reason)
        assertEquals(1, pinAsks.size)
    }

    @Test fun answeringAPinRequestClearsTheWarning() = runTest {
        sessions.markUntrusted("c1", "screen text")
        assertNull(policy.admitPinUse(call(Tier.ACT, outbound = null)) { Answer.APPROVED })
        policy.admit(call(Tier.OUTBOUND))
        assertNull(asked.single().provenance)
    }

    @Test fun batchAsksOnceAndCoversExactlyItsSteps() = runTest {
        val approved = mutableSetOf<String>()
        val a = call(Tier.OUTBOUND, args = listOf("Sam", "hi"), approved = approved)
        val b = call(Tier.OUTBOUND, args = listOf("Priya", "hi"), approved = approved)
        val local = call(Tier.ACT, args = listOf("tap"), approved = approved)
        assertNull(policy.askBatch(call(Tier.METADATA, approved = approved), listOf(a, local, b)))
        assertEquals(1, asked.size)
        assertEquals(listOf(1, 3), asked.single().steps.map { it.number })
        assertNull(policy.admit(a)); assertNull(policy.admit(b))
        assertEquals(1, asked.size)
        assertNull(policy.admit(a))
        assertEquals(2, asked.size)
        val other = call(Tier.OUTBOUND, args = listOf("Jo", "hi"), approved = approved)
        policy.admit(other)
        assertEquals(3, asked.size)
    }

    @Test fun `a batch step is asked again when what it changes is no longer what the owner saw`() = runTest {
        val approved = mutableSetOf<String>()
        var state = "before"
        val edit = call(Tier.OUTBOUND, outbound = null, approved = approved, findState = { state })
        assertNull(policy.askBatch(call(Tier.METADATA, approved = approved), listOf(edit)))
        state = "after"
        assertNull(policy.admit(edit))
        assertEquals(2, asked.size)
        state = "before"
        assertNull(policy.admit(edit))
        assertEquals(2, asked.size)
    }

    @Test fun batchDeclinedRunsNothing() = runTest {
        answer = Answer.DECLINED
        val approved = mutableSetOf<String>()
        val a = call(Tier.OUTBOUND, args = listOf("Sam", "hi"), approved = approved)
        assertEquals("declined", policy.askBatch(call(Tier.METADATA, approved = approved), listOf(a))?.reason)
        assertTrue(approved.isEmpty())
    }

    @Test fun batchSkipsKindsThatDontAsk() = runTest {
        asking[Outbound.TEXTS] = false
        val approved = mutableSetOf<String>()
        assertNull(policy.askBatch(call(Tier.METADATA, approved = approved), listOf(call(Tier.OUTBOUND, approved = approved))))
        assertTrue(asked.isEmpty())
    }

    @Test fun whyIsNeverPartOfTheSignedCommand() = runTest {
        val c = call(Tier.OUTBOUND, args = listOf("--to", "+61 400", "--why", "you asked me to", "hi", "--why=again"))
        assertNull(policy.admit(c))
        assertEquals("receptor x --to '+61 400' hi", asked.single().action)
        assertEquals("receptor x --to a -- --why b", Policy.commandLine(call(Tier.OUTBOUND, args = listOf("--to", "a", "--", "--why", "b"))))
    }

    @Test fun aWordTakenAsAnOptionValueIsNeverReadAsTheReason() = runTest {
        val c = call(Tier.OUTBOUND, args = listOf("--fields", "--why", "/data/secret.txt", "--why", "holiday photo"))
        assertNull(policy.admit(c))
        assertEquals("receptor x --fields --why /data/secret.txt", asked.single().action)
        assertEquals("receptor x --fields --from-stdin a", Policy.commandLine(call(Tier.OUTBOUND, args = listOf("--fields", "--from-stdin", "a"))))
        assertEquals("receptor x --fields=--why a", Policy.commandLine(call(Tier.OUTBOUND, args = listOf("--fields=--why", "a"))))
    }

    @Test fun aReasonThatLooksLikeAnOptionIsLeftOutWhole() {
        assertEquals("receptor x a", Policy.commandLine(call(Tier.OUTBOUND, args = listOf("--why", "--json", "a"))))
        assertEquals("receptor x a", Policy.commandLine(call(Tier.OUTBOUND, args = listOf("--why", "--", "a"))))
    }

    @Test fun aReadOnlyAgentIsRefusedActingAndSendingWithoutAsking() = runTest {
        c1 = AgentMode.READ_ONLY.settings
        for (tier in listOf(Tier.ACT, Tier.OUTBOUND)) {
            val refused = policy.admit(call(tier))
            assertEquals("read-only", refused?.reason, "$tier")
            assertEquals(Exit.DENIED, refused?.code)
            assertEquals("This agent is set to Read only.", refused?.message)
            assertEquals("Sam can change it in Receptor, on Claude's page.", refused?.hint)
        }
        assertEquals("read-only", policy.admit(call(Tier.OUTBOUND, outbound = null))?.reason)
        assertTrue(asked.isEmpty())
        assertNull(policy.admit(call(Tier.READ)))
        assertNull(policy.admit(call(Tier.METADATA)))
    }

    @Test fun aReadOnlyAgentIsRefusedABatchThatActsWithoutAsking() = runTest {
        c1 = AgentMode.READ_ONLY.settings
        val approved = mutableSetOf<String>()
        val read = call(Tier.READ, approved = approved)
        val send = call(Tier.OUTBOUND, approved = approved)
        assertEquals("read-only", policy.askBatch(call(Tier.METADATA, approved = approved), listOf(read, send))?.reason)
        assertEquals("read-only", policy.askBatch(call(Tier.METADATA, approved = approved), listOf(read, call(Tier.ACT, approved = approved)))?.reason)
        assertNull(policy.askBatch(call(Tier.METADATA, approved = approved), listOf(read)))
        assertTrue(asked.isEmpty())
        assertTrue(approved.isEmpty())
    }

    @Test fun anUnknownConnectionIsRefusedEverythingButHarmlessCalls() = runTest {
        for (tier in listOf(Tier.READ, Tier.ACT, Tier.OUTBOUND)) {
            assertEquals("unavailable", policy.admit(call(tier, conn = "unknown"))?.reason, "$tier")
        }
        assertEquals("unavailable", policy.askBatch(call(Tier.METADATA, conn = "unknown"), listOf(call(Tier.READ, conn = "unknown")))?.reason)
        assertNull(policy.admit(call(Tier.METADATA, conn = "unknown")))
        assertTrue(asked.isEmpty())
    }

    @Test fun askMeFirstAsksForAReadAndForAnAct() = runTest {
        c1 = AgentMode.ASK_ME_FIRST.settings
        assertNull(policy.admit(call(Tier.READ)))
        assertNull(policy.admit(call(Tier.ACT)))
        assertEquals(listOf(RequestKind.STEP, RequestKind.STEP), asked.map { it.kind })
        answer = Answer.DECLINED
        assertEquals("declined", policy.admit(call(Tier.READ))?.reason)
    }

    @Test fun askMeFirstAsksOnceForASend() = runTest {
        c1 = AgentMode.ASK_ME_FIRST.settings
        assertNull(policy.admit(call(Tier.OUTBOUND)))
        assertEquals(RequestKind.STEP, asked.single().kind)
        assertTrue(unasked.isEmpty())
    }

    @Test fun `ask me first passes the view path and exact action to the request`() = runTest {
        c1 = AgentMode.ASK_ME_FIRST.settings
        val path = "/tmp/some notes.txt"
        assertNull(policy.admitView(Caller("c1", "Claude", "g"), path))
        val request = asked.single()
        assertEquals(RequestKind.STEP, request.kind)
        assertEquals(path, request.viewPath)
        assertEquals("view $path", request.action)
    }

    @Test fun harmlessCallsNeverAskUnderAskMeFirst() = runTest {
        c1 = AgentMode.ASK_ME_FIRST.settings
        repeat(3) { assertNull(policy.admit(call(Tier.METADATA))) }
        assertTrue(asked.isEmpty())
    }

    @Test fun askMeFirstAsksOnceForABatchAndItsStepsRunWithoutAskingAgain() = runTest {
        c1 = AgentMode.ASK_ME_FIRST.settings
        val approved = mutableSetOf<String>()
        val read = call(Tier.READ, args = listOf("read"), approved = approved)
        val tap = call(Tier.ACT, args = listOf("tap"), approved = approved)
        val send = call(Tier.OUTBOUND, args = listOf("Sam", "hi"), approved = approved)
        val harmless = call(Tier.METADATA, args = listOf("status"), approved = approved)
        assertNull(policy.askBatch(call(Tier.METADATA, approved = approved), listOf(harmless, read, tap, send)))
        assertEquals(RequestKind.STEP, asked.single().kind)
        assertEquals(listOf(2, 3, 4), asked.single().steps.map { it.number })
        listOf(harmless, read, tap, send).forEach { assertNull(policy.admit(it)) }
        assertEquals(1, asked.size)
    }

    @Test fun anAgentThatAsksEveryStepButCannotActIsRefusedAnActWithoutARequest() = runTest {
        c1 = AgentMode.READ_ONLY.settings.copy(asksEveryStep = true)
        for (tier in listOf(Tier.ACT, Tier.OUTBOUND)) {
            assertEquals(Reason.READ_ONLY, policy.admit(call(tier))?.refusal)
        }
        assertTrue(asked.isEmpty())
        assertNull(policy.admit(call(Tier.READ)))
        assertEquals(RequestKind.STEP, asked.single().kind)
    }

    @Test fun aPausedAgentCannotViewAFile() = runTest {
        paused += "c1"
        assertEquals(Reason.PAUSED, policy.admitView(Caller("c1", "Claude", "g"), "/tmp/notes.txt")?.refusal)
        assertTrue(asked.isEmpty())
    }

    @Test fun anAgentPausedWhileItsRequestIsOpenIsRefusedThoughTheAnswerIsApproved() = runTest {
        onAsk = { paused += "c1" }
        assertEquals(Reason.PAUSED, policy.admit(call(Tier.OUTBOUND))?.refusal)
        assertEquals(1, asked.size)
    }

    @Test fun anAgentPausedWhileItsBatchRequestIsOpenIsRefusedAndNothingIsPreApproved() = runTest {
        onAsk = { paused += "c1" }
        val approved = mutableSetOf<String>()
        val refused = policy.askBatch(call(Tier.METADATA, approved = approved), listOf(call(Tier.OUTBOUND, approved = approved)))
        assertEquals(Reason.PAUSED, refused?.refusal)
        assertEquals(1, asked.size)
        assertTrue(approved.isEmpty())
    }

    @Test fun aPerAgentPauseNamesTheAgentWhileAGlobalPauseNamesReceptor() = runTest {
        paused += "c1"
        val agentRefusal = policy.admit(call(Tier.READ, clientName = "Test Agent 1"))
        assertEquals(Reason.PAUSED, agentRefusal?.refusal)
        assertEquals("Test Agent 1", PausedText.findPausedAgent(agentRefusal?.message))

        paused.clear()
        answer = Answer.PAUSED
        val receptorRefusal = policy.admit(call(Tier.OUTBOUND, clientName = "Test Agent 1"))
        assertEquals(Reason.PAUSED, receptorRefusal?.refusal)
        assertNull(PausedText.findPausedAgent(receptorRefusal?.message))
    }
}
