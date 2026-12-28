package receptor.core.policy

import kotlinx.coroutines.test.runTest
import receptor.core.Clock
import receptor.core.Exit
import receptor.core.cli.Args
import receptor.core.cli.Call
import receptor.core.cli.Caller
import receptor.core.cli.Command
import receptor.core.cli.CommandRegistry
import receptor.core.cli.FakeIo
import receptor.core.cli.Outbound
import receptor.core.cli.Tier
import receptor.core.audit.ExecAuditDetail
import receptor.core.mcp.ToolName
import receptor.core.mcp.jsonObjectOf
import receptor.core.sandbox.SandboxSlot
import receptor.core.wire.buildFrontInstance
import receptor.core.wire.buildSandboxInstance
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SendGateTest {
    private val runtime = buildFrontInstance("first1")
    private var now = 0L
    private val asked = mutableListOf<ConfirmRequest>()
    private var answer = Answer.APPROVED
    private val sessions = Sessions(Clock { now })
    private var asksForTexts = false
    private var gateOn = true
    private val sent = mutableListOf<String>()
    private val unasked = mutableListOf<Outbound>()
    private val settings = object : Settings {
        override fun findAgent(connectionId: String) = AgentMode.AUTOPILOT.settings.copy(
            asking = if (asksForTexts) setOf(Outbound.TEXTS) else emptySet(),
            asksAfterReading = gateOn,
        )
        override fun isAgentPaused(connectionId: String) = false
        override fun prepareUnaskedNotice(call: Call, kind: Outbound): () -> Unit = {}.also { unasked += kind }
        override val ownerName = "Sam"
    }
    private var whileWaiting: () -> Unit = {}
    private val policy = Policy({ asked += it; whileWaiting(); answer }, sessions, settings, Clock { now })

    private val smsSend = object : Command() {
        override val name = "sms send"
        override val summary = ""
        override val tier = Tier.OUTBOUND
        override fun outbound(call: Call) = Outbound.TEXTS
        override suspend fun run(call: Call): Int { sent += call.rawArgs.joinToString(" "); return Exit.OK }
    }
    private val commands = CommandRegistry({}, policy).apply { group("sms", "Texts"); add(smsSend) }
    private val caller = Caller("c1", "Claude", "g")

    private fun send(to: String, approved: MutableSet<String>? = null, connectionId: String = caller.connectionId): Call =
        Call(smsSend, Args.parse(listOf(to, "hi"), smsSend.allOptions()), caller.copy(connectionId = connectionId, preApproved = approved), FakeIo(), listOf(to, "hi"), {})

    private suspend fun dispatchSend(to: String) = commands.dispatch(listOf("sms", "send", to, "hi"), caller, FakeIo())

    @Test fun aSendAsksWhenItsKindAsksOrTheAgentReadOtherPeoplesWordsWithTheGateOn() {
        val bools = listOf(false, true)
        for (asks in bools) for (gate in bools) for (tainted in bools) {
            assertEquals(asks || (gate && tainted), SendGate.shouldAsk(asks, gate, tainted), "asks=$asks gate=$gate tainted=$tainted")
        }
    }

    @Test fun smsSendThroughCommandsAsksOnlyWhenTheGateIsOnAndTheAgentHasRead() = runTest {
        val cases = listOf(
            Triple(true, true, true),
            Triple(true, false, false),
            Triple(false, true, false),
            Triple(false, false, false),
        )
        for ((gate, hasRead, expectAsked) in cases) {
            asked.clear(); sent.clear(); sessions.clear()
            gateOn = gate
            if (hasRead) sessions.markUntrusted("c1", "notification text")
            assertEquals(Exit.OK, dispatchSend("Priya"), "gate=$gate read=$hasRead")
            assertEquals(expectAsked, asked.isNotEmpty(), "gate=$gate read=$hasRead")
            assertEquals(listOf("Priya hi"), sent)
        }
    }

    @Test fun aSendWhoseKindAsksAlwaysAsksWhateverWasRead() = runTest {
        asksForTexts = true
        gateOn = false
        assertEquals(Exit.OK, dispatchSend("Priya"))
        assertEquals(1, asked.size)
    }

    @Test fun aTaintedSendShowsWhatWasReadAndHidesNothingElse() = runTest {
        sessions.markUntrusted("c1", "notification text")
        assertNull(policy.admit(send("Priya")))
        val request = asked.single()
        assertEquals(RequestKind.OUTBOUND, request.kind)
        assertEquals("Claude recently read notification text", request.provenance)
        assertTrue(unasked.isEmpty())
    }

    @Test fun onlyApprovingEndsTheTaintAndTimeAloneNeverDoes() = runTest {
        sessions.markUntrusted("c1", "notification text")
        now += 365L * 24 * 60 * 60_000
        answer = Answer.DECLINED
        assertEquals("declined", policy.admit(send("Priya"))?.reason)
        assertEquals("declined", policy.admit(send("Priya"))?.reason)
        assertEquals(2, asked.size)

        answer = Answer.APPROVED
        assertNull(policy.admit(send("Jo")))
        assertEquals(3, asked.size)
        assertNull(policy.admit(send("Jo")))
        assertEquals(3, asked.size)
        assertEquals(listOf(Outbound.TEXTS), unasked)
    }

    @Test fun anUnansweredRequestKeepsTheTaint() = runTest {
        sessions.markUntrusted("c1", "notification text")
        answer = Answer.NO_ANSWER
        assertEquals("no-answer", policy.admit(send("Priya"))?.reason)
        answer = Answer.APPROVED
        assertNull(policy.admit(send("Priya")))
        assertEquals(2, asked.size)
    }

    @Test fun theTaintBelongsToTheConnectionThatRead() = runTest {
        sessions.markUntrusted("other", "notification text")
        assertNull(policy.admit(send("Priya")))
        assertTrue(asked.isEmpty())
    }

    @Test fun aBatchWithATaintedSendAsksOnceAndCoversItsSends() = runTest {
        sessions.markUntrusted("c1", "notification text")
        val approved = mutableSetOf<String>()
        val a = send("Priya", approved)
        val b = send("Jo", approved)
        assertNull(policy.askBatch(send("batch", approved), listOf(a, b)))
        assertEquals(1, asked.size)
        assertEquals(2, asked.single().steps.size)
        assertNotNull(asked.single().provenance)
        assertNull(policy.admit(a)); assertNull(policy.admit(b))
        assertEquals(1, asked.size)
    }

    @Test fun aBatchWithNoReadAndAskingOffDoesNotAsk() = runTest {
        val approved = mutableSetOf<String>()
        assertNull(policy.askBatch(send("batch", approved), listOf(send("Priya", approved))))
        assertTrue(asked.isEmpty())
        assertTrue(approved.isEmpty())
    }

    @Test fun withTheGateOffATaintedSendOrBatchNeverAsks() = runTest {
        gateOn = false
        sessions.markUntrusted("c1", "notification text")
        val approved = mutableSetOf<String>()
        assertNull(policy.askBatch(send("batch", approved), listOf(send("Priya", approved))))
        assertNull(policy.admit(send("Priya")))
        assertTrue(asked.isEmpty())
        assertEquals(listOf(Outbound.TEXTS), unasked)
    }

    @Test fun aConnectionFromBeforeARestartAsksOnceAndANewOneDoesNot() = runTest {
        sessions.markStartedBeforeRestart(listOf("c1"))
        assertNull(policy.admit(send("Priya")))
        assertEquals("Claude may have read other people's words before Receptor restarted", asked.single().provenance)
        assertNull(policy.admit(send("Priya")))
        assertEquals(1, asked.size)

        assertNull(policy.admit(send("Priya", connectionId = "new")))
        assertEquals(1, asked.size)
    }

    @Test fun aReadAfterARestartIsWhatTheRequestShows() = runTest {
        sessions.markStartedBeforeRestart(listOf("c1"))
        sessions.markUntrusted("c1", "screen text")
        now += 5 * 60_000
        assertNull(policy.admit(send("Priya")))
        assertEquals("Claude recently read screen text (5 min ago)", asked.single().provenance)
    }

    @Test fun aReadWhileARequestWaitsStillTaintsAfterTheAnswer() = runTest {
        sessions.markUntrusted("c1", "notification text")
        whileWaiting = { sessions.markUntrusted("c1", "screen text") }
        assertNull(policy.admit(send("Priya")))
        whileWaiting = {}
        assertNull(policy.admit(send("Jo")))
        assertEquals(2, asked.size)
        assertEquals("Claude recently read screen text", asked.last().provenance)
        assertNull(policy.admit(send("Jo")))
        assertEquals(2, asked.size)
    }

    @Test fun aReadWhileABatchWaitsStillTaintsAfterTheAnswer() = runTest {
        sessions.markUntrusted("c1", "notification text")
        whileWaiting = { sessions.markUntrusted("c1", "screen text") }
        val approved = mutableSetOf<String>()
        assertNull(policy.askBatch(send("batch", approved), listOf(send("Priya", approved))))
        whileWaiting = {}
        assertNull(policy.admit(send("Jo")))
        assertEquals(2, asked.size)
    }

    @Test fun aConnectionStaysTaintedWhileItsJobRunsWhateverTheOwnerAnswers() = runTest {
        sessions.markJobRunning("c1", "call1", runtime)
        assertNull(policy.admit(send("Priya")))
        assertEquals("Claude may be reading other people's words with a program it left running", asked.single().provenance)
        assertNull(policy.admit(send("Priya")))
        assertEquals(2, asked.size)

        sessions.markJobEnded("c1", "call1")
        assertNull(policy.admit(send("Priya")))
        assertEquals(2, asked.size)
    }

    @Test fun pausingEndsEveryJobsHoldOnTheTaint() = runTest {
        sessions.markJobRunning("c1", "call1", runtime)
        sessions.endAllJobs()
        assertNull(policy.admit(send("Priya")))
        assertTrue(asked.isEmpty())
    }

    @Test fun aJobHoldsTheTaintFromItsStartingReportEvenWhenItsIdReportIsLost() = runTest {
        val detail = jsonObjectOf(ExecAuditDetail.CALL to "call1", ExecAuditDetail.COMMAND to "python3 job.py").toString()
        fun report(outcome: String) = RuntimeTaint.markFromReport(sessions, "c1", ToolName.EXEC, detail, outcome, runtime) {}
        report(ExecAuditDetail.JOB_STARTING)
        answer = Answer.APPROVED
        assertNull(policy.admit(send("Priya")))
        assertNull(policy.admit(send("Priya")))
        assertEquals(2, asked.size)

        report(ExecAuditDetail.JOB_ENDED)
        assertNull(policy.admit(send("Priya")))
        assertEquals(2, asked.size)
    }

    @Test fun aTriggerScriptHoldsTheTaintWhileItRunsAndLeavesAReadBehind() = runTest {
        RuntimeTaint.markTriggerScriptStarted(sessions, "c1", "run1", "sh ~/on-message.sh", runtime)
        assertNull(policy.admit(send("Priya")))
        assertEquals("Claude may have read other people's words with its own program", asked.single().provenance)
        assertNull(policy.admit(send("Priya")))
        assertEquals(2, asked.size)

        sessions.markJobEnded("c1", "run1")
        assertNull(policy.admit(send("Priya")))
        assertEquals(2, asked.size)
    }

    @Test fun aTriggerThatRunsOneReceptorCommandReadsNothing() = runTest {
        RuntimeTaint.markTriggerScriptStarted(sessions, "c1", "run1", "receptor sms send Priya 'Good morning'", runtime)
        assertNull(policy.admit(send("Priya")))
        assertTrue(asked.isEmpty())
        RuntimeTaint.markTriggerScriptStarted(sessions, "c1", "run2", "receptor sms send Priya \"\$RECEPTOR_EVENT\"", runtime)
        assertNull(policy.admit(send("Priya")))
        assertEquals(1, asked.size)
    }

    @Test fun removingASandboxEndsOnlyThatSandboxsJobs() = runTest {
        val removed = buildSandboxInstance(SandboxSlot.OFFLINE1, "sandbox1")
        sessions.markJobRunning("c1", "inRemoved", removed)
        sessions.markJobRunning("c2", "inFront", runtime)
        sessions.endJobsOf(removed.peer)
        assertNull(policy.admit(send("Priya")))
        assertTrue(asked.isEmpty())
        assertNull(policy.admit(send("Priya", connectionId = "c2")))
        assertEquals(1, asked.size)
    }
}
