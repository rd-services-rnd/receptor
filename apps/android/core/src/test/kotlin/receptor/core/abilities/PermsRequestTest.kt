package receptor.core.abilities

import kotlinx.coroutines.test.runTest
import receptor.core.Exit
import receptor.core.audit.AuditLog
import receptor.core.audit.MemoryAuditStore
import receptor.core.Clock
import receptor.core.items.ReadHarness
import kotlin.test.Test
import kotlin.test.assertEquals

class PermsRequestTest {
    private class Requests : PermissionRequests {
        var log = PermissionRequestLog()
        val usable = mutableSetOf<AbilityId>()
        val shown = mutableListOf<String>()
        override val ownerName = "Sam"
        override fun isOnThisPhone(ability: AbilityId) = ability != AbilityId.HEALTH
        override fun canUse(connectionId: String, ability: AbilityId) = ability in usable
        override fun decide(wanted: PermissionRequest): PermissionRequestDecision =
            log.decide(wanted, NOW_MS).also { if (it is PermissionRequestDecision.Ask) log = log.withRequest(it.request, NOW_MS) }

        override fun showToOwner(request: PermissionRequest, agentName: String) {
            shown += "$agentName ${request.abilities.joinToString { it.key }} ${request.words.quoted}"
        }
    }

    private val requests = Requests()
    private val audit = AuditLog(MemoryAuditStore(), Clock { NOW_MS })
    private val phone = ReadHarness(NOW_MS, listOf(PermsRequest(requests, { "r1" }) { audit }))
    private val why = arrayOf("--why", "to see which apps you've stopped using")

    private suspend fun ask(vararg abilities: String) = phone.run("perms", "request", *abilities, *why)

    @Test fun `asking shows the owner once, records it, and answers at once`() = runTest {
        assertEquals(Exit.OK, ask("usage"))
        assertEquals("""{"ability":"usage","state":"waiting","expires":"1970-01-02T00:00:01Z"}""", phone.rows.single().toString())
        assertEquals(ReadHarness.listPinnedFields("perms request"), phone.rows.single().keys.toList())
        assertEquals(Exit.OK, ask("usage"))
        assertEquals(listOf("Agent usage “to see which apps you've stopped using”"), requests.shown)
        assertEquals(listOf("a perms.request usage: to see which apps you've stopped using"), audit.recent(5).map { "${it.actor} ${it.action} ${it.detail}" })
    }

    @Test fun `an ability the agent can use already is on and isn't asked for`() = runTest {
        requests.usable += AbilityId.USAGE
        assertEquals(Exit.OK, ask("usage"))
        assertEquals("""{"ability":"usage","state":"on"}""", phone.rows.single().toString())
        assertEquals(emptyList(), requests.shown)
        assertEquals(Exit.OK, ask("contacts", "usage"))
        assertEquals(listOf("contacts waiting", "usage on"), listStates())
        assertEquals(1, requests.shown.size)
        assertEquals(setOf(AbilityId.CONTACTS), requests.log.requests.single().abilities)
    }

    @Test fun `another request waits its turn, and a declined one is refused with the owner's name`() = runTest {
        ask("usage")
        assertEquals(Exit.RETRY_LATER, ask("location"))
        assertEquals("""{"error":"busy","message":"Your last request is still waiting on the phone.","hint":"Wait for an answer to it first.","exit":75}""", phone.error.trim())
        requests.log = requests.log.withAnswer("r1", setOf(AbilityId.USAGE), NOW_MS)
        assertEquals(Exit.DENIED, ask("usage"))
        assertEquals("""{"error":"declined","message":"Sam didn't turn that on.","hint":"Carry on without it, and don't ask again for an hour.","exit":77}""", phone.error.trim())
    }

    @Test fun `an ability the owner was never asked about isn't called turned down`() = runTest {
        ask("usage")
        requests.log = requests.log.withAnswer("r1", setOf(AbilityId.USAGE), NOW_MS)
        assertEquals(Exit.DENIED, ask("location"))
        assertEquals(
            """{"error":"declined","message":"Sam wasn't asked about location. An earlier request, for usage, was turned down, so asking for abilities is paused for up to an hour.",""" +
                """"hint":"Carry on without it, and don't ask for another ability for an hour. Sam can turn it on in Receptor, under Abilities or on this agent's page.","exit":77}""",
            phone.error.trim(),
        )
        assertEquals(listOf("Agent usage “to see which apps you've stopped using”"), requests.shown)
    }

    @Test fun `after a partly declined request the declined part says so beside a new one`() = runTest {
        ask("usage", "contacts")
        requests.log = requests.log.withAnswer("r1", setOf(AbilityId.CONTACTS), NOW_MS)
        requests.usable += AbilityId.USAGE
        assertEquals(Exit.OK, ask("usage", "contacts", "location"))
        assertEquals(listOf("usage on", "contacts declined", "location waiting"), listStates())
    }

    @Test fun `a request that can't be asked says what to change`() = runTest {
        val all = "notifications, screen, health, location, messages, contacts, files, usage, sensors, agent_notifications, camera, playback"
        for ((words, message) in listOf(
            listOf("--why", "x") to "Name an ability: $all.",
            listOf("calendar", "--why", "x") to "There's no ability called 'calendar'. Use $all.",
            listOf("usage", "contacts", "files", "camera", "--why", "x") to "Ask for up to 3 abilities at once.",
            listOf("usage") to PermissionRequestText.MISSING_WHY,
            listOf("usage", "--why", "a".repeat(121)) to "Keep it to 120 characters.",
        )) {
            assertEquals(Exit.USAGE, phone.run("perms", "request", *words.toTypedArray()))
            assertEquals("receptor perms request: $message\nRun 'receptor perms request --help'.\n", phone.error)
        }
        assertEquals(Exit.UNAVAILABLE, ask("health"))
        assertEquals("""{"error":"unavailable","message":"This phone doesn't have health.","hint":"Run receptor perms to see what it has.","exit":69}""", phone.error.trim())
        assertEquals(emptyList(), requests.shown)
    }

    private fun listStates() = phone.rows.map { "${it.getValue("ability")} ${it.getValue("state")}".replace("\"", "") }

    private companion object {
        const val NOW_MS = 1_000L
    }
}
