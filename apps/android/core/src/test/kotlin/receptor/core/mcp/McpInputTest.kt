package receptor.core.mcp

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import receptor.core.expected.CaseTable
import receptor.core.expected.ExpectedText

class McpInputTest {
    private val calls = mutableListOf<Triple<String, JsonObject, String?>>()
    private val principal = Principal("connection", "client", "Authenticated", "grant", receptor.core.wire.ExecMode.RECEPTOR)
    private val host = object : ToolHost {
        override fun tools(principal: receptor.core.mcp.Principal) = listOf(ToolDef("exec", "Run", "Run", JsonObject(emptyMap())))
        override suspend fun call(name: String, arguments: JsonObject, context: ToolContext): ToolResult {
            calls += Triple(name, arguments, context.clientName)
            assertEquals(principal, context.principal)
            context.progress("working")
            return ToolResult.text("done")
        }
    }
    private val inputFailures = mutableListOf<String>()
    private val server = McpServer(host, "receptor", "test", { "instructions" }, inputFailures::add)

    @Test fun malformedOptionalClientNamesDoNotBreakToolCalls() = runTest {
        for (metadata in listOf(""" "clientInfo":{"name":{}} """, """ "_meta":{"io.modelcontextprotocol/clientInfo":{"name":[]}} """)) {
            val body = """{"id":1,"method":"tools/call","params":{"name":"exec",$metadata}}"""
            val request = assertIs<Parsed.Ok>(server.parse(body) { null }).request
            val reply = server.execute(request, principal, null)
            assertEquals(200, reply.status)
            assertIs<JsonObject>(reply.body!!["result"])
            assertEquals(null, calls.last().third)
        }
    }

    @Test fun malformedEnvelopesKeepTheirExactErrors() {
        val cases = mapOf(
            "{" to (-32700 to "Parse error"),
            "[]" to (-32600 to "Send one JSON-RPC message per POST; batches are not supported"),
            "null" to (-32600 to "Send one JSON-RPC message per POST; batches are not supported"),
            "{}" to (-32600 to "Missing method (clients must not POST responses)"),
            """{"id":7,"method":{}}""" to (-32600 to "Missing method (clients must not POST responses)"),
        )
        for ((body, expected) in cases) {
            val reply = assertIs<Parsed.Fail>(server.parse(body) { null }).reply
            assertEquals(400, reply.status)
            val error = reply.body!!["error"]!!.jsonObject
            assertEquals(expected.first.toString(), error["code"]!!.jsonPrimitive.content)
            assertEquals(expected.second, error["message"]!!.jsonPrimitive.content)
        }
    }

    @Test fun missingAndUnknownNamesRemainExecutionErrors() = runTest {
        for ((params, message) in listOf("{}" to "Missing tool name", """{"name":false}""" to "Unknown tool: false")) {
            val request = assertIs<Parsed.Ok>(server.parse("""{"id":1,"method":"tools/call","params":$params}""") { null }).request
            val reply = server.execute(request, principal, null)
            assertEquals(200, reply.status)
            assertEquals(buildJsonObject {
                put("jsonrpc", "2.0")
                put("id", 1)
                put("error", buildJsonObject { put("code", -32602); put("message", message) })
            }, reply.body)
        }
        assertEquals(emptyList(), calls)
    }

    @Test fun nonObjectArgumentsDefaultEmptyAndMetadataDoesNotSupplyIdentity() = runTest {
        val body = """{"id":{},"method":"tools/call","params":{"name":"exec","arguments":[],"clientInfo":{"name":true},"principal":{"grant":"untrusted"}}}"""
        val request = assertIs<Parsed.Ok>(server.parse(body) { null }).request
        assertEquals(200, server.execute(request, principal, null).status)
        assertEquals<List<Triple<String, JsonObject, String?>>>(listOf(Triple("exec", JsonObject(emptyMap()), null)), calls)
    }

    @Test fun unusedMalformedClientMetadataLogsWithoutChangingTheReply() = runTest {
        val notification = assertIs<Parsed.Ok>(server.parse("""{"method":"tools/call","params":{"name":"exec","clientInfo":{"name":[]}}}""") { null }).request
        assertEquals(202, server.execute(notification, principal, null).status)
        val unknown = assertIs<Parsed.Ok>(server.parse("""{"id":1,"method":"tools/call","params":{"name":"unknown","clientInfo":{"name":{}}}}""") { null }).request
        val reply = server.execute(unknown, principal, null)
        assertEquals("Unknown tool: unknown", reply.body!!["error"]!!.jsonObject["message"]!!.jsonPrimitive.content)
        assertEquals(listOf("Invalid MCP client metadata", "Invalid MCP client metadata", "Invalid MCP tool input"), inputFailures)
    }

    @Test fun envelopeAndDispatchOutputsStayIdenticalAcrossInputShapes() = runTest {
        val methods = listOf("initialize", "tools/call", "tools/list", "server/discover", "ping", "resources/list", "prompts/list", "unknown", "false")
        val params = listOf(
            "null", "[]", "false", "{}", """{"protocolVersion":"2025-06-18"}""",
            """{"name":"exec","arguments":{"cmd":"echo"}}""", """{"name":false,"arguments":{}}""",
            """{"name":"exec","arguments":[],"clientInfo":{"name":42}}""",
            """{"name":"exec","clientInfo":{"name":{}}}""",
            """{"name":"exec","_meta":{"progressToken":[1],"io.modelcontextprotocol/clientInfo":{"name":"Meta"}},"clientInfo":{"name":"Fallback"}}""",
            """{"name":"exec","_meta":{"io.modelcontextprotocol/clientInfo":{"name":null}},"clientInfo":{"name":"Fallback"}}""",
            """{"name":"exec","_meta":{"io.modelcontextprotocol/protocolVersion":"2026-07-28"}}""",
        )
        val headers = listOf(
            emptyMap(), mapOf("MCP-Protocol-Version" to "2025-11-25"),
            mapOf("MCP-Protocol-Version" to "unknown"),
            mapOf("MCP-Protocol-Version" to " 2026-07-28 ", "Mcp-Method" to "tools/call", "Mcp-Name" to "=?base64?ZXhlYw==?="),
        )
        val table = CaseTable("method", "params", "headers", "id")
        for (method in methods) for (p in params) for (h in headers) for (id in listOf("", "\"id\":null,", "\"id\":[],", "\"id\":1,")) {
            val notes = mutableListOf<JsonObject>()
            val parsed = server.parse("""{${id}"method":"$method","params":$p}""") { h[it] }
            val reply = try {
                when (parsed) {
                    is Parsed.Fail -> parsed.reply
                    is Parsed.Ok -> server.execute(parsed.request, principal) { notes += it }
                }.let { "${it.status}:${it.body}" }
            } catch (e: Exception) {
                "${e.javaClass.simpleName}:${e.message}"
            }
            table.add("$reply\nprogress: $notes", method, p, h, id)
        }
        ExpectedText.requireMatch(this@McpInputTest, "mcp-replies.txt", table.render())
    }
}
