package receptor.core.agents

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.protocol.ProtocolFiles

class AgentPhonesProtocolTest {
    private val file = ProtocolFiles.getObject("phone-agents.json")
    private val list = file.getValue("list").jsonObject
    private val start = file.getValue("start").jsonObject
    private val finish = file.getValue("finish").jsonObject

    private fun JsonElement?.toTexts() = (this as JsonArray).map { it.jsonPrimitive.content }

    private fun JsonObject.getPath() = getValue("call").jsonObject.getValue("path").jsonPrimitive.content

    @Test fun `the calls are the ones in the agreed file`() {
        assertEquals(list.getPath(), AgentPhonesCalls.LIST_PATH)
        assertEquals(start.getPath(), AgentPhonesCalls.toStartPath("{id}"))
        assertEquals(finish.getPath(), AgentPhonesCalls.toFinishPath("{id}"))
    }

    @Test fun `the word that says this app can join a connected app is the agreed one`() {
        assertEquals(file.getValue("enrol").jsonObject.getValue("field").jsonPrimitive.content, AgentPhonesCalls.JOINS_AGENTS)
    }

    @Test fun `every refusal in the agreed file is known, and no other`() {
        assertEquals(file.getValue("refusalStatuses").jsonObject.keys, AgentPhonesRefusal.entries.map { it.wire }.toSet())
        assertEquals(finish.getValue("refusalsThatKeepTheTicket").toTexts().toSet(), AgentPhonesRefusal.entries.filter { it.keepsTicket }.map { it.wire }.toSet())
        assertEquals(file.getValue("refusalField").jsonPrimitive.content, AgentPhonesRefusal.FIELD)
        assertEquals(file.getValue("unsupportedStatus").jsonPrimitive.int, AgentPhonesReply.UNSUPPORTED_STATUS)
    }

    @Test fun `every example list is read`() {
        val examples = list.getValue("exampleReplies").jsonObject
        assertEquals(listOf(ConnectedAgent.SIGNED_IN, ConnectedAgent.SIGNED_OUT), list.getValue("states").toTexts())
        examples.forEach { (name, reply) ->
            val expected = reply.jsonObject.getValue("agents").jsonArray.size
            assertEquals(expected, assertNotNull(ConnectedAgent.parseList(reply.jsonObject), name).size, name)
        }
    }

    @Test fun `the example addition starts and finishes`() {
        val ticket = assertNotNull(AdditionTicket.parse(start.getValue("exampleReply").jsonObject, "https://mcp.example.com"))
        assertEquals("https://claude.ai/oauth/client.json", ticket.authorizeParams["client_id"])
        assertEquals("https://mcp.example.com", ticket.base)
        val requests = start.getValue("exampleRequests").jsonObject
        assertEquals(requests.getValue("add this phone"), AgentPhonesCalls.buildStart(null))
        assertEquals(requests.getValue("replace another phone"), AgentPhonesCalls.buildStart("iphone"))
        val sent = finish.getValue("exampleRequest").jsonObject
        assertEquals(sent, AgentPhonesCalls.buildFinish(ticket.ticket, sent.getValue("location").jsonPrimitive.content))
        assertEquals("iphone", AgentPhonesCalls.parseFinish(finish.getValue("exampleReply").jsonObject))
    }

    @Test fun `a refusal is read before the status`() {
        val refusal = file.getValue("exampleRefusal").toString()
        assertEquals(AgentPhonesReply.Refused(AgentPhonesRefusal.SIGNED_OUT), AgentPhonesReply.parse(404, refusal) { it })
        assertIs<AgentPhonesReply.Unsupported>(AgentPhonesReply.parse(404, "Not found") { it })
        assertIs<AgentPhonesReply.Unclear>(AgentPhonesReply.parse(401, "Unknown phone") { it })
        assertIs<AgentPhonesReply.Unclear>(AgentPhonesReply.parse(200, "[]") { it })
    }
}
