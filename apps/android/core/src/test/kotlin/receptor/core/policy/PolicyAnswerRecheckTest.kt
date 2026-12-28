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
import receptor.core.cli.Reason
import receptor.core.cli.Tier
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PolicyAnswerRecheckTest {
    private val agents = mutableMapOf("c1" to AgentMode.TRUSTED.settings)
    private var ran = 0
    private val settings = object : Settings {
        override fun findAgent(connectionId: String) = agents[connectionId]
        override fun isAgentPaused(connectionId: String) = false
    }
    private val removeAgentThenApprove = Confirmer { request ->
        agents.remove(request.connectionId)
        Answer.APPROVED
    }
    private val policy = Policy(removeAgentThenApprove, Sessions(Clock { 0 }), settings, Clock { 0 })
    private val send = object : Command() {
        override val name = "x"
        override val summary = ""
        override val tier = Tier.OUTBOUND
        override fun outbound(call: Call) = null
        override suspend fun run(call: Call): Int {
            ran++
            return Exit.OK
        }
    }

    private fun call(caller: Caller) = Call(send, Args.parse(emptyList(), send.allOptions()), caller, FakeIo(), emptyList(), {})

    @Test fun aCommandApprovedAfterItsAgentWasRemovedDoesNotRun() = runTest {
        val commands = CommandRegistry({}, policy).apply { add(send) }
        var refusal: Reason? = null

        val exit = commands.dispatch(listOf("x"), Caller("c1", "Claude", "g1"), FakeIo()) { _, _, failure -> refusal = failure?.refusal }

        assertEquals(Exit.UNAVAILABLE, exit)
        assertEquals(Reason.UNAVAILABLE, refusal)
        assertEquals(0, ran)
    }

    @Test fun aBatchApprovedAfterItsAgentWasRemovedIsRefusedAndNothingIsPreApproved() = runTest {
        val approved = mutableSetOf<String>()
        val batch = call(Caller("c1", "Claude", "g1", preApproved = approved))

        val refused = policy.askBatch(batch, listOf(batch))

        assertEquals(Reason.UNAVAILABLE, refused?.refusal)
        assertTrue(approved.isEmpty())
    }
}
