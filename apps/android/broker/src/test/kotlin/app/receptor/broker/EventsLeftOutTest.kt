package app.receptor.broker

import app.receptor.broker.abilities.Abilities
import app.receptor.broker.events.EventJournal
import app.receptor.broker.events.Events
import app.receptor.broker.events.EventsList
import app.receptor.broker.events.EventsWait
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import receptor.core.Clock
import receptor.core.Exit
import receptor.core.abilities.AbilityChoice
import receptor.core.abilities.AbilityId
import receptor.core.cli.Call
import receptor.core.cli.Caller
import receptor.core.cli.CommandRegistry
import receptor.core.features.Features
import receptor.core.events.EventFilter
import receptor.core.policy.AgentMode
import receptor.core.policy.Policy
import receptor.core.policy.Sessions
import receptor.core.policy.Settings
import kotlin.test.Test
import kotlin.test.assertEquals

class EventsLeftOutTest {
    private val caller = Caller("b", "Agent B", "")
    private var abilitiesOn = AbilityId.entries.toSet() - setOf(AbilityId.MESSAGES, AbilityId.LOCATION)
    private val journal = object : EventJournal {
        val event = Events.Event(7, 0, "power.connected", null, JsonObject(emptyMap()), false, null)

        override fun lastSeq() = 6L

        override fun list(connectionId: String, afterSeq: Long, sinceMs: Long, type: String?, filter: EventFilter, limit: Int) = listOf(event)

        override suspend fun wait(connectionId: String, afterSeq: Long, type: String?, filter: EventFilter, timeoutMs: Long, limit: Int) = listOf(event)
    }
    private val clock = Clock { 0 }
    private val policy = Policy({ error("Event reads should not ask") }, Sessions(clock), object : Settings {
        override fun findAgent(connectionId: String) = AgentMode.CAREFUL.settings

        override fun isAgentPaused(connectionId: String) = false

        override fun ability(call: Call) = Abilities.check(call, Features.BASE, "Sam", { id -> AbilityChoice.build(true, id in abilitiesOn) }) {}
    }, clock)
    private val app = BrokerApp()
    private val commands = CommandRegistry({}, policy).apply {
        add(EventsList(app, { journal }) { abilitiesOn })
        add(EventsWait(app, { journal }) { abilitiesOn })
    }

    private fun run(vararg argv: String): PathIo = runBlocking {
        PathIo(emptyMap()).also { assertEquals(Exit.OK, commands.dispatch(argv.toList(), caller, it)) }
    }

    @Test fun `a broad list omits unavailable Places events from the warning`() {
        val io = run("events", "list")
        assertEquals("Left out: events from Calls (off).\n", io.err.toString())
        assertEquals("seq\ttime\ttype\n7\t1970-01-01T00:00:00Z\tpower.connected\n", io.out.toString())
    }

    @Test fun `a broad wait says what it left out before the next sequence number`() {
        val io = run("events", "wait", "--type", "*")
        assertEquals("Left out: events from Calls (off).\nnext: --since 7\n", io.err.toString())
    }

    @Test fun `a query that left nothing out adds no line`() {
        assertEquals("", run("events", "list", "--type", "power").err.toString())
        abilitiesOn = AbilityId.entries.toSet()
        assertEquals("", run("events", "list").err.toString())
    }
}
