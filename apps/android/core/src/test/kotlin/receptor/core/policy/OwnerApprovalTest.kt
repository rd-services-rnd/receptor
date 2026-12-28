package receptor.core.policy

import kotlinx.coroutines.test.runTest
import receptor.core.Clock
import receptor.core.cli.Args
import receptor.core.cli.Call
import receptor.core.cli.Caller
import receptor.core.cli.Command
import receptor.core.cli.FakeIo
import receptor.core.cli.Outbound
import receptor.core.cli.Reason
import receptor.core.cli.Tier
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OwnerApprovalTest {
    private var agent = AgentMode.TRUSTED.settings.copy(asking = emptySet(), asksAfterReading = true)
    private var answer = Answer.APPROVED
    private var requests = 0
    private val sessions = Sessions(Clock { 0 })
    private val settings = object : Settings {
        override fun findAgent(connectionId: String) = agent
        override fun isAgentPaused(connectionId: String) = false
    }
    private val policy = Policy({ requests++; answer }, sessions, settings, Clock { 0 })
    private val addWebhook = object : Command() {
        override val name = "x"
        override val summary = ""
        override val tier = Tier.OUTBOUND
        override fun outbound(call: Call) = Outbound.WEBHOOKS
        override suspend fun run(call: Call) = 0
    }

    private fun call(preApproved: MutableSet<String>? = null) =
        Call(addWebhook, Args.parse(emptyList(), addWebhook.allOptions()), Caller("c1", "Claude", "g1", preApproved = preApproved), FakeIo(), emptyList(), {})

    @Test fun aCommandSentWithoutAskingIsNotApprovedByTheOwner() = runTest {
        val call = call()

        assertNull(policy.admit(call))

        assertEquals(0, requests)
        assertFalse(call.isApprovedByOwner)
    }

    @Test fun aYesAskedForOnlyBecauseTheAgentReadUntrustedTextIsAnApproval() = runTest {
        sessions.markUntrusted("c1", "messages")
        val call = call()

        assertNull(policy.admit(call))

        assertEquals(1, requests)
        assertTrue(call.isApprovedByOwner)
    }

    @Test fun aYesToEveryStepIsAnApproval() = runTest {
        agent = agent.copy(asksEveryStep = true, code = CodeAccess.NONE)
        val call = call()

        assertNull(policy.admit(call))

        assertTrue(call.isApprovedByOwner)
    }

    @Test fun aStepApprovedWithItsBatchIsApproved() = runTest {
        sessions.markUntrusted("c1", "messages")
        val approved = mutableSetOf<String>()
        val step = call(approved)

        assertNull(policy.askBatch(call(approved), listOf(step)))
        assertNull(policy.admit(step))

        assertEquals(1, requests)
        assertTrue(step.isApprovedByOwner)
    }

    @Test fun aNoIsNotAnApproval() = runTest {
        sessions.markUntrusted("c1", "messages")
        answer = Answer.DECLINED
        val call = call()

        assertEquals(Reason.DECLINED, policy.admit(call)?.refusal)

        assertFalse(call.isApprovedByOwner)
    }
}
