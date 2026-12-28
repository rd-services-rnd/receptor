package receptor.core.policy

import kotlinx.coroutines.test.runTest
import receptor.core.Clock
import receptor.core.Exit
import receptor.core.cli.Call
import receptor.core.cli.Caller
import receptor.core.cli.Command
import receptor.core.cli.CommandRegistry
import receptor.core.cli.FakeIo
import receptor.core.cli.Outbound
import receptor.core.cli.Tier
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AgentModesThroughCommandsTest {
    private val agents = mapOf(
        "ro" to AgentMode.READ_ONLY,
        "careful" to AgentMode.CAREFUL,
        "auto" to AgentMode.AUTOPILOT,
        "first" to AgentMode.ASK_ME_FIRST,
    )
    private val asked = mutableListOf<ConfirmRequest>()
    private val ran = mutableListOf<String>()
    private val settings = object : Settings {
        override fun findAgent(connectionId: String) = agents[connectionId]?.settings
        override fun isAgentPaused(connectionId: String) = false
        override val ownerName = "Sam"
    }
    private val policy = Policy({ asked += it; Answer.APPROVED }, Sessions(Clock { 0 }), settings, Clock { 0 })

    private fun command(name: String, tier: Tier, kind: Outbound? = null) = object : Command() {
        override val name = name
        override val summary = ""
        override val tier = tier
        override fun outbound(call: Call) = kind
        override suspend fun run(call: Call): Int { ran += "${call.caller.connectionId} $name"; return Exit.OK }
    }

    private val registry = CommandRegistry({}, policy).apply {
        group("sms", "Texts")
        group("screen", "Screen")
        group("notif", "Notifications")
        add(command("sms send", Tier.OUTBOUND, Outbound.TEXTS))
        add(command("screen tap", Tier.ACT))
        add(command("notif list", Tier.READ))
        add(command("status", Tier.METADATA))
    }

    private suspend fun run(connectionId: String, vararg argv: String): Pair<Int, FakeIo> {
        val io = FakeIo()
        return registry.dispatch(argv.toList(), Caller(connectionId, connectionId, "g"), io) to io
    }

    @Test fun readOnlyIsRefusedATapThatCarefulRuns() = runTest {
        val (refused, io) = run("ro", "screen", "tap")
        assertEquals(Exit.DENIED, refused)
        assertTrue("read-only" in io.err.toString(), io.err.toString())
        assertEquals(Exit.OK, run("careful", "screen", "tap").first)
        assertEquals(listOf("careful screen tap"), ran)
        assertTrue(asked.isEmpty())
    }

    @Test fun carefulAsksBeforeATextAndAutopilotDoesNot() = runTest {
        assertEquals(Exit.OK, run("careful", "sms", "send", "Priya", "hi").first)
        assertEquals(listOf("careful"), asked.map { it.connectionId })
        assertEquals(Exit.OK, run("auto", "sms", "send", "Priya", "hi").first)
        assertEquals(1, asked.size)
        assertEquals(listOf("careful sms send", "auto sms send"), ran)
    }

    @Test fun askMeFirstAsksForAReadButNotForStatus() = runTest {
        assertEquals(Exit.OK, run("first", "notif", "list").first)
        assertEquals(Exit.OK, run("first", "status").first)
        assertEquals(listOf(RequestKind.STEP), asked.map { it.kind })
        assertEquals(listOf("first notif list", "first status"), ran)
    }

    @Test fun anUnknownConnectionIsRefused() = runTest {
        val (code, io) = run("gone", "notif", "list")
        assertEquals(Exit.UNAVAILABLE, code)
        assertTrue("unavailable" in io.err.toString(), io.err.toString())
        assertTrue(ran.isEmpty())
    }
}
