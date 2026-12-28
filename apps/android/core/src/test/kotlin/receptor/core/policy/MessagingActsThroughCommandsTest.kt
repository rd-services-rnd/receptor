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
import receptor.core.cli.Tier
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MessagingActsThroughCommandsTest {
    private val agents = mapOf(
        "trusted" to AgentMode.TRUSTED,
        "careful" to AgentMode.CAREFUL,
        "auto" to AgentMode.AUTOPILOT,
    )
    private val asked = mutableListOf<ConfirmRequest>()
    private val ran = mutableListOf<String>()
    private var answer = Answer.APPROVED
    private val paused = mutableSetOf<String>()
    private var pausesWhenRun = false
    private var messagingAct: MessagingAct? = null
    private val sessions = Sessions(Clock { 0 })
    private val settings = object : Settings {
        override fun findAgent(connectionId: String) = agents[connectionId]?.settings
        override fun isAgentPaused(connectionId: String) = connectionId in paused
        override val ownerName = "Sam"
    }
    private val policy = Policy({ asked += it; answer }, sessions, settings, Clock { 0 })

    private fun inApp(name: String, isAct: Boolean) = object : Command() {
        override val name = name
        override fun isMessagingAct(call: Call) = isAct
        override val summary = ""
        override val tier = Tier.ACT
        override suspend fun run(call: Call): Int {
            val pkg = call.args.positionals.first()
            if (pausesWhenRun) paused += call.caller.connectionId
            policy.admitMessagingAct(call, canActWithoutAsking = pkg != "example.limited") { messagingAct }?.let { throw it }
            ran += "${call.caller.connectionId} $name $pkg"
            return Exit.OK
        }
    }

    private val readNotifications = object : Command() {
        override val name = "notif list"
        override val summary = ""
        override val tier = Tier.READ
        override suspend fun run(call: Call): Int {
            sessions.markUntrusted(call.caller.connectionId, "notifications")
            return Exit.OK
        }
    }

    private val registry = CommandRegistry({}, policy).apply {
        group("screen", "Screen")
        group("notif", "Notifications")
        add(inApp("screen tap", isAct = true))
        add(inApp("screen type", isAct = true))
        add(inApp("screen swipe", isAct = false))
        add(readNotifications)
    }

    private suspend fun run(connectionId: String, vararg argv: String): Pair<Int, FakeIo> {
        val io = FakeIo()
        return registry.dispatch(argv.toList(), Caller(connectionId, connectionId, "g"), io) to io
    }

    @Test fun aSwipeThatPressesAButtonAsksInTheRestrictedApp() = runTest {
        val swipe = inApp("screen swipe", isAct = false)
        val call = Call(swipe, Args.parse(listOf("example.limited"), swipe.allOptions()), Caller("trusted", "trusted", "g"), FakeIo(), listOf("example.limited")) {}
        policy.admitMessagingAct(call, canActWithoutAsking = false)
        assertEquals(0, asked.size)
        policy.admitMessagingAct(call, canActWithoutAsking = false, isMessagingAct = true)
        assertEquals(1, asked.size)
    }

    @Test fun trustedAsksEveryTimeOnlyInTheRestrictedApp() = runTest {
        assertEquals(Exit.OK, run("trusted", "screen", "tap", "example.allowed").first)
        assertTrue(asked.isEmpty())
        run("trusted", "notif", "list")
        assertEquals(Exit.OK, run("trusted", "screen", "tap", "org.example.notes").first)
        assertTrue(asked.isEmpty())
        assertEquals(Exit.OK, run("trusted", "screen", "tap", "example.limited").first)
        assertEquals(listOf(RequestKind.MESSAGING_ACT), asked.map { it.kind })
        assertTrue(asked.single().provenance != null)
        assertEquals("receptor screen tap example.limited", asked.single().action)
        assertEquals(Exit.OK, run("trusted", "screen", "tap", "example.limited").first)
        assertEquals(2, asked.size)
    }

    @Test fun aCarefulAgentIsAlwaysAskedInAMessagingAppButNotForASwipe() = runTest {
        assertEquals(Exit.OK, run("careful", "screen", "type", "example.limited", "hello").first)
        assertEquals(Exit.OK, run("careful", "screen", "tap", "example.limited").first)
        assertEquals(Exit.OK, run("careful", "screen", "swipe", "example.limited").first)
        assertEquals(2, asked.size)
        assertTrue(asked.all { it.kind == RequestKind.MESSAGING_ACT && it.provenance == null })
    }

    @Test fun autopilotRespectsTheAppChoice() = runTest {
        run("auto", "notif", "list")
        assertEquals(Exit.OK, run("auto", "screen", "tap", "example.limited").first)
        assertEquals(1, asked.size)
    }

    @Test fun `the messaging request carries screen details alongside the command`() = runTest {
        val act = MessagingAct.Tap("Chat", chat = "Sam", typedText = "Hello", element = "Send")
        messagingAct = act
        assertEquals(Exit.OK, run("careful", "screen", "tap", "example.limited").first)
        assertEquals(act, asked.single().messagingAct)
        assertEquals("receptor screen tap example.limited", asked.single().action)
    }

    @Test fun aDeclineRefusesTheActAndKeepsTheTaint() = runTest {
        run("trusted", "notif", "list")
        answer = Answer.DECLINED
        val (code, io) = run("trusted", "screen", "tap", "example.limited")
        assertEquals(Exit.DENIED, code)
        assertTrue("declined" in io.err.toString(), io.err.toString())
        assertTrue(ran.isEmpty())
        assertTrue(sessions.of("trusted").tainted)
    }

    @Test fun noAnswerRefusesTheAct() = runTest {
        answer = Answer.NO_ANSWER
        val (_, io) = run("careful", "screen", "tap", "example.limited")
        assertTrue("no-answer" in io.err.toString(), io.err.toString())
        assertTrue(ran.isEmpty())
    }

    @Test fun anAgentPausedAfterItsCommandWasAdmittedIsRefusedWithoutAsking() = runTest {
        pausesWhenRun = true
        val (_, io) = run("careful", "screen", "tap", "example.limited")
        assertTrue("paused" in io.err.toString(), io.err.toString())
        assertTrue(asked.isEmpty())
        assertTrue(ran.isEmpty())
    }
}
