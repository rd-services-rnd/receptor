package app.receptor.broker

import app.receptor.broker.abilities.Abilities
import app.receptor.broker.events.EventsList
import app.receptor.broker.events.EventsWait
import app.receptor.broker.events.TriggerAdd
import app.receptor.broker.phone.LocFix
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.Clock
import receptor.core.Exit
import receptor.core.abilities.AbilityChoice
import receptor.core.abilities.AbilityId
import receptor.core.abilities.AbilitySwitch
import receptor.core.cli.Call
import receptor.core.cli.Caller
import receptor.core.cli.CommandRegistry
import receptor.core.features.Features
import receptor.core.policy.AgentMode
import receptor.core.policy.Policy
import receptor.core.policy.Sessions
import receptor.core.policy.Settings
import kotlin.test.Test
import kotlin.test.assertEquals

class AgentAbilityDispatchTest {
    @Test fun `location reaches only agents allowed by both switches`() = runBlocking {
        val a = Caller("a", "Agent A", "")
        val b = Caller("b", "Agent B", "")
        val narrowed = setOf(b.connectionId)
        var isPhoneOn = true
        val notices = mutableListOf<Pair<String, AbilityId>>()
        val fixes = mutableListOf<String>()
        val clock = Clock { 0 }
        val policy = Policy({ error("Location reads should not ask") }, Sessions(clock), object : Settings {
            override fun findAgent(connectionId: String) = AgentMode.CAREFUL.settings

            override fun isAgentPaused(connectionId: String) = false

            override fun ability(call: Call) =
                Abilities.check(call, Features.BASE, { id ->
                    assertEquals(AbilityId.LOCATION, id)
                    AbilityChoice.build(isPhoneOn, call.caller.connectionId !in narrowed)
                }) { id -> notices += call.caller.connectionId to id }
        }, clock)
        val commands = CommandRegistry({}, policy).apply {
            add(LocFix({ null }) { call ->
                fixes += call.caller.connectionId
                Exit.OK
            })
        }

        suspend fun refuses(caller: Caller, blocking: AbilitySwitch, message: String, hint: String) {
            val io = PathIo(emptyMap())
            val recorded = mutableListOf<AbilitySwitch?>()
            assertEquals(Exit.DENIED, commands.dispatch(listOf("loc", "fix", "--json"), caller, io) { _, _, failure -> recorded += failure?.blockingAbilitySwitch })
            assertEquals(listOf<AbilitySwitch?>(blocking), recorded)
            val error = Json.parseToJsonElement(io.err.toString()).jsonObject
            assertEquals("ability-off", error.getValue("error").jsonPrimitive.content)
            assertEquals(message, error.getValue("message").jsonPrimitive.content)
            assertEquals(hint, error.getValue("hint").jsonPrimitive.content)
        }

        assertEquals(Exit.OK, commands.dispatch(listOf("loc", "fix"), a, PathIo(emptyMap())))
        refuses(b, AbilitySwitch.AGENT, "Location is off for Agent B.", "To ask for it, run receptor perms request location --why \"<what you need it for>\".")
        isPhoneOn = false
        listOf(a, b).forEach { caller ->
            refuses(caller, AbilitySwitch.PHONE, "Location is off.",
                "To ask for it, run receptor perms request location --why \"<what you need it for>\".")
        }
        assertEquals(listOf(a.connectionId), fixes)
        assertEquals(listOf(b.connectionId, a.connectionId, b.connectionId).map { it to AbilityId.LOCATION }, notices)
    }

    @Test fun `event reads and triggers are refused while the ability their event type needs is off`() = runBlocking {
        val a = Caller("a", "Agent A", "")
        val b = Caller("b", "Agent B", "")
        val offForB = setOf(AbilityId.NOTIFICATIONS, AbilityId.MESSAGES, AbilityId.LOCATION)
        var isPhoneOn = true
        val notices = mutableListOf<Pair<String, AbilityId>>()
        val clock = Clock { 0 }
        val policy = Policy({ error("Refused event commands should not ask") }, Sessions(clock), object : Settings {
            override fun findAgent(connectionId: String) = AgentMode.CAREFUL.settings

            override fun isAgentPaused(connectionId: String) = false

            override fun ability(call: Call) =
                Abilities.check(call, Features.BASE, { id ->
                    AbilityChoice.build(isPhoneOn, call.caller.connectionId != b.connectionId || id !in offForB)
                }) { id -> notices += call.caller.connectionId to id }
        }, clock)
        val app = BrokerApp()
        val commands = CommandRegistry({}, policy).apply {
            add(EventsList(app))
            add(EventsWait(app))
            add(TriggerAdd(app))
        }

        suspend fun refuses(argv: List<String>, caller: Caller, message: String, hint: String) {
            val io = PathIo(emptyMap())
            assertEquals(Exit.DENIED, commands.dispatch(argv + "--json", caller, io), argv.joinToString(" "))
            val error = Json.parseToJsonElement(io.err.toString()).jsonObject
            assertEquals("ability-off", error.getValue("error").jsonPrimitive.content)
            assertEquals(message, error.getValue("message").jsonPrimitive.content)
            assertEquals(hint, error.getValue("hint").jsonPrimitive.content)
        }

        fun toHint(ability: String) = "To ask for it, run receptor perms request $ability --why \"<what you need it for>\"."
        refuses(listOf("events", "list", "--type", "notification"), b, "Notifications is off for Agent B.", toHint("notifications"))
        refuses(listOf("events", "wait", "--type", "sms.received"), b, "Calls is off for Agent B.", toHint("messages"))
        refuses(listOf("trigger", "add", "--on", "call.state", "--run", "true"), b, "Calls is off for Agent B.", toHint("messages"))
        refuses(listOf("trigger", "add", "--on", "geofence.enter", "--webhook", "https://example.test/hook"), b, "Location is off for Agent B.", toHint("location"))
        isPhoneOn = false
        refuses(listOf("events", "list", "--type", "notification.posted"), a, "Notifications is off.",
            "To ask for it, run receptor perms request notifications --why \"<what you need it for>\".")
        assertEquals(
            listOf(
                b.connectionId to AbilityId.NOTIFICATIONS,
                b.connectionId to AbilityId.MESSAGES,
                b.connectionId to AbilityId.MESSAGES,
                b.connectionId to AbilityId.LOCATION,
                a.connectionId to AbilityId.NOTIFICATIONS,
            ),
            notices,
        )
    }
}
