package receptor.server.hosted

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receiveText
import io.ktor.server.response.respondText
import io.ktor.server.routing.RoutingCall
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import java.net.URLEncoder
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import receptor.core.Clock
import receptor.core.ReceptorJson
import receptor.core.agents.AdditionProgress.Problem
import receptor.core.agents.AgentPhonesReply
import receptor.core.agents.ConnectedAgent
import receptor.core.agents.ConnectedPhone
import receptor.core.agents.PhoneAddition
import receptor.core.connect.SignInCollection
import receptor.core.sha256B64Url
import receptor.server.hosted.PhoneAdding.Outcome

class PhoneAddingTest : GatewayLinkFixture() {
    private class Answer(val status: Int, val body: String)

    private val old = ConnectedPhone("pixel", "Pixel", lastSeenAtMs = 1, mayBeReplaced = true)
    private val agent = ConnectedAgent("0".repeat(32), "claude.ai", isSignedIn = true, listOf(old))
    private val verifier = "v".repeat(64)
    private val state = "5".repeat(32)
    private val calls = mutableListOf<Pair<String, String>>()
    private val bearers = mutableSetOf<String?>()
    private var startAnswer = Answer(200, buildTicket())
    private val finishAnswers = ArrayDeque<Answer>()
    private var isListedAsMember = false
    private var listStatus = 200

    private fun buildTicket(expiresAtMs: Long = System.currentTimeMillis() + 300_000, resource: String = "$gatewayBase/mcp"): String {
        val query = listOf(
            "client_id" to CLIENT, "redirect_uri" to REDIRECT, "response_type" to "code", "code_challenge_method" to "S256",
            "code_challenge" to sha256B64Url(verifier), "state" to state, "resource" to resource,
        ).joinToString("&") { (key, value) -> "$key=${URLEncoder.encode(value, Charsets.UTF_8)}" }
        return """{"ticket":"sealed","authorizeQuery":"$query","expiresAtMs":$expiresAtMs}"""
    }

    private suspend fun RoutingCall.note(name: String, answer: Answer) {
        calls += name to receiveText()
        bearers += request.headers[HttpHeaders.Authorization]
        respondText(answer.body, ContentType.Application.Json, HttpStatusCode.fromValue(answer.status))
    }

    private fun relay(block: suspend (PhoneAdding) -> Unit) = gateway {
        routing {
            get("/v1/phone/agents") {
                val device = if (isListedAsMember) """{"device":"pixel-2","name":"Pixel","lastSeenAtMs":1,"isThisPhone":true,"isSignedOut":false,"mayBeReplaced":false}""" else ""
                call.note("list", Answer(listStatus, """{"agents":[{"id":"${agent.id}","appName":"Claude","appHost":"claude.ai","state":"signed_in","lastUsedAtMs":null,"phones":[$device]}]}"""))
            }
            post("/v1/phone/agents/{id}/addition") { call.note("start", startAnswer) }
            post("/v1/phone/agents/{id}/addition/finish") { call.note("finish", finishAnswers.removeFirst()) }
        }
        block(PhoneAdding(AgentPhonesClient(link, gatewayBase) {}, auth, Clock(System::currentTimeMillis)) { METADATA })
    }

    private suspend fun add(adding: PhoneAdding, approves: Boolean = true, replaces: ConnectedPhone? = null): Outcome = coroutineScope {
        val outcome = async { adding.add(agent, PhoneAddition("Claude", replaces)) }
        withTimeout(10_000) { while (pendings.isEmpty()) delay(5) }
        auth.decide(pendings.single().id, approves)
        outcome.await()
    }

    private fun findBody(name: String): JsonObject = ReceptorJson.parseToJsonElement(calls.first { it.first == name }.second).jsonObject

    @Test fun `the owner's own request needs no number and its code goes only to the relay`() = relay { adding ->
        finishAnswers += Answer(200, """{"device":"pixel-2"}""")
        val added = assertIs<Outcome.Added>(add(adding, replaces = old))
        assertNull(pendings.single().numberToMatch)
        assertNull(pendings.single().reconnect)
        assertEquals("pixel", findBody("start")["replaces"]?.jsonPrimitive?.content)
        val location = findBody("finish")["location"]!!.jsonPrimitive.content
        assertTrue(location.startsWith("$REDIRECT?") && "state=$state" in location)
        assertEquals(listOf("start", "finish"), calls.map { it.first })
        assertEquals(1, bearers.size)
        val code = Regex("code=([^&]+)").find(location)!!.groupValues[1]
        val form = mapOf("grant_type" to "authorization_code", "code" to code, "client_id" to CLIENT, "redirect_uri" to REDIRECT, "code_verifier" to verifier)
        assertEquals(200, auth.token(form, null, "$gatewayBase/mcp").status)
        assertTrue(auth.isSignedIn(assertNotNull(added.connection).id))
    }

    @Test fun `adding keeps every other phone and names none`() = relay { adding ->
        finishAnswers += Answer(200, """{"device":"pixel-2"}""")
        assertIs<Outcome.Added>(add(adding))
        assertEquals(emptySet(), findBody("start").keys)
    }

    @Test fun `cancelling sends nothing back`() = relay { adding ->
        assertEquals(Outcome.Declined, add(adding, approves = false))
        assertEquals(listOf("start"), calls.map { it.first })
        assertEquals(emptyList(), auth.connections())
    }

    @Test fun `a relay that is briefly offline is asked again with the same ticket`() = relay { adding ->
        finishAnswers += Answer(503, """{"error":"offline"}""")
        finishAnswers += Answer(200, """{"device":"pixel-2"}""")
        assertIs<Outcome.Added>(add(adding))
        val finishes = calls.filter { it.first == "finish" }
        assertEquals(2, finishes.size)
        assertEquals(1, finishes.toSet().size)
    }

    @Test fun `a lost answer is settled by listing again`() = relay { adding ->
        isListedAsMember = true
        finishAnswers += Answer(502, "")
        assertIs<Outcome.Added>(add(adding))
        assertEquals(listOf("start", "finish", "list"), calls.map { it.first })
    }

    @Test fun `a failed finish hands back the approval that nobody can use`() = relay { adding ->
        finishAnswers += Answer(410, """{"error":"expired"}""")
        val failed = assertIs<Outcome.Failed>(add(adding))
        assertEquals(Problem.EXPIRED, failed.problem)
        assertFalse(SignInCollection.hasEverCollected(assertNotNull(failed.unfinished)))
    }

    @Test fun `an approval is kept while nobody can say whether the phone was added`() = relay { adding ->
        listStatus = 502
        finishAnswers += Answer(502, "")
        val failed = assertIs<Outcome.Failed>(add(adding))
        assertEquals(Problem.NOT_REACHED, failed.problem)
        assertNull(failed.unfinished)
    }

    @Test fun `a repeated finish that says already added counts as added`() = relay { adding ->
        isListedAsMember = true
        finishAnswers += Answer(503, """{"error":"try_later"}""")
        finishAnswers += Answer(409, """{"error":"already_added"}""")
        assertIs<Outcome.Added>(add(adding))
    }

    @Test fun `a refused start asks the owner nothing`() = relay { adding ->
        val problems = listOf("full", "update_needed", "unknown_device").map {
            startAnswer = Answer(409, """{"error":"$it"}""")
            assertIs<Outcome.Failed>(adding.add(agent, PhoneAddition("Claude"))).problem
        }
        assertEquals(listOf(Problem.FULL, Problem.UPDATE_NEEDED, Problem.CHOOSE_AGAIN), problems)
        assertEquals(emptyList(), pendings)
    }

    @Test fun `a relay that lists phones but cannot add one is told apart from a failure`() = relay { adding ->
        startAnswer = Answer(404, "")
        assertEquals(Outcome.Unsupported, adding.add(agent, PhoneAddition("Claude")))
    }

    @Test fun `a ticket for another address is not opened`() = relay { adding ->
        startAnswer = Answer(200, buildTicket(resource = "https://elsewhere.example/mcp"))
        assertIs<Outcome.Failed>(adding.add(agent, PhoneAddition("Claude")))
        assertEquals(emptyList(), pendings)
    }

    @Test fun `a relay without these calls is told apart from a failure`() = gateway {
        assertEquals(AgentPhonesReply.Unsupported, AgentPhonesClient(link, gatewayBase) {}.list())
    }

    private companion object {
        const val CLIENT = "https://claude.ai/oauth/client.json"
        const val REDIRECT = "https://claude.ai/api/mcp/auth_callback"
        val METADATA = ReceptorJson.parseToJsonElement("""{"client_id":"$CLIENT","client_name":"Claude","redirect_uris":["$REDIRECT"],"token_endpoint_auth_method":"none"}""").jsonObject
    }
}
