package app.receptor.broker

import app.receptor.broker.commands.BrokerCommands
import app.receptor.broker.screen.ScreenDump
import app.receptor.broker.screen.ScreenSwipe
import app.receptor.broker.screen.ScreenTap
import app.receptor.broker.screen.recordScreenSnapshot
import kotlinx.coroutines.runBlocking
import receptor.core.Clock
import receptor.core.Exit
import receptor.core.cli.CommandRegistry
import receptor.core.cli.Gate
import receptor.core.policy.Sessions
import receptor.core.cli.Args
import receptor.core.cli.Call
import receptor.core.cli.Caller
import receptor.core.cli.Command
import receptor.core.features.Feature
import receptor.core.features.Features
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertContains

class MessagingActCommandsTest {
    private val caller = Caller("connection-1", "Test", "grant")

    private fun call(command: Command, vararg argv: String) =
        Call(command, Args.parse(argv.toList(), command.allOptions()), caller, PathIo(emptyMap()), argv.toList()) {}

    @Test fun `swipe rejects four numbers before requesting approval and shows the point syntax`() = runBlocking {
        val swipe = ScreenSwipe(BrokerApp()) { 24 }
        var admitted = false
        val registry = CommandRegistry({}, Gate { admitted = true; null }).apply { add(swipe) }
        val io = PathIo(emptyMap())
        val exit = registry.dispatch(listOf("screen", "swipe", "672", "900", "672", "2300"), caller, io)
        assertEquals(false, admitted)
        assertEquals(Exit.USAGE, exit)
        assertContains(io.err.toString(), "screen swipe <x1,y1> <x2,y2>")
    }

    @Test fun onlyScreenTextThatReachesTheAgentTaintsTheSession() {
        val app = BrokerApp()
        val sessions = Sessions(Clock { 1L })
        val tap = call(ScreenTap(app), "--at=10,20")
        sessions.recordScreenSnapshot(tap)
        assertEquals(false, sessions.of(caller.connectionId).tainted)
        sessions.recordScreenSnapshot(call(ScreenDump(app)))
        sessions.recordScreenSnapshot(tap)
        assertEquals(true, sessions.of(caller.connectionId).tainted)
    }

    @Test fun onlyTapsTypingAndShortSwipesAskInAMessagingApp() {
        val registry = BrokerCommands.registry(BrokerApp(), { Features(Feature.entries.toSet()) }) { null }
        val swipe = ScreenSwipe(BrokerApp()) { 24 }
        val commands = registry.commands().filterNot { it.name == swipe.name }
        assertEquals(listOf("screen tap", "screen type"), commands.filter { it.isMessagingAct(call(it)) }.map { it.name })
    }

    @Test fun aSwipeWithinTheTouchSlopIsATapAndALongerOneIsNot() {
        val swipe = ScreenSwipe(BrokerApp()) { 24 }
        assertEquals(true, swipe.isMessagingAct(call(swipe, "540,1200", "540,1200")))
        assertEquals(true, swipe.isMessagingAct(call(swipe, "540,1200", "541,1200")))
        assertEquals(true, swipe.isMessagingAct(call(swipe, "540,1200", "556,1216")))
        assertEquals(false, swipe.isMessagingAct(call(swipe, "540,1200", "558,1216")))
        assertEquals(false, swipe.isMessagingAct(call(swipe, "540,1600", "540,400")))
    }

    @Test fun theTouchSlopComesFromThePhone() {
        val narrow = ScreenSwipe(BrokerApp()) { 8 }
        val wide = ScreenSwipe(BrokerApp()) { 48 }
        assertEquals(false, narrow.isMessagingAct(call(narrow, "540,1200", "560,1200")))
        assertEquals(true, wide.isMessagingAct(call(wide, "540,1200", "560,1200")))
    }
}
