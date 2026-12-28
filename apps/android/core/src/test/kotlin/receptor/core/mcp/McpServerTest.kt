package receptor.core.mcp

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class McpServerTest {
    private val echo = object : ToolHost {
        override fun tools(principal: receptor.core.mcp.Principal) = listOf(
            ToolDef("exec", "Run", "Runs things", buildJsonObject { put("type", "object") }),
            ToolDef("view", "View", "Views things", buildJsonObject { put("type", "object") }),
        )
        override suspend fun call(name: String, arguments: JsonObject, context: ToolContext): ToolResult {
            context.progress("working")
            return ToolResult.text("$name:${arguments["cmd"]?.jsonPrimitive?.content}")
        }
    }
    private val inputFailures = mutableListOf<String>()
    private val server = McpServer(echo, "receptor", "0.1", { "Use exec." }, inputFailures::add)
    private val principal = Principal("k1", "c1", "Test", "g", receptor.core.wire.ExecMode.RECEPTOR)

    private fun modern(method: String, params: String = "", id: Int = 1) =
        """{"jsonrpc":"2.0","id":$id,"method":"$method","params":{$params${if (params.isEmpty()) "" else ","}"_meta":{"io.modelcontextprotocol/protocolVersion":"2026-07-28","io.modelcontextprotocol/clientInfo":{"name":"T","version":"1"}}}}"""

    private fun headers(vararg pairs: Pair<String, String>): (String) -> String? {
        val map = pairs.associate { it.first.lowercase() to it.second }
        return { map[it.lowercase()] }
    }

    @Test fun discoverWorks() = runTest {
        val p = server.parse(modern("server/discover"), headers("MCP-Protocol-Version" to "2026-07-28", "Mcp-Method" to "server/discover"))
        val req = assertIs<Parsed.Ok>(p).request
        val reply = server.execute(req, principal, null)
        assertEquals(200, reply.status)
        val result = reply.body!!["result"]!!.jsonObject
        assertEquals("complete", result["resultType"]!!.jsonPrimitive.content)
        assertTrue(result["supportedVersions"]!!.jsonArray.contains(JsonPrimitive("2026-07-28")))
        assertEquals("receptor", result["_meta"]!!.jsonObject["io.modelcontextprotocol/serverInfo"]!!.jsonObject["name"]!!.jsonPrimitive.content)
    }

    @Test fun toolsListSortedAndCacheable() = runTest {
        val req = assertIs<Parsed.Ok>(server.parse(modern("tools/list"), headers("MCP-Protocol-Version" to "2026-07-28", "Mcp-Method" to "tools/list"))).request
        val result = server.execute(req, principal, null).body!!["result"]!!.jsonObject
        assertEquals(listOf("exec", "view"), result["tools"]!!.jsonArray.map { it.jsonObject["name"]!!.jsonPrimitive.content })
        assertEquals("private", result["cacheScope"]!!.jsonPrimitive.content)
    }

    @Test fun headerMismatchRejected() {
        val body = modern("tools/call", """"name":"exec","arguments":{"cmd":"ls"}""")
        val missing = server.parse(body, headers("MCP-Protocol-Version" to "2026-07-28", "Mcp-Method" to "tools/call"))
        val reply = assertIs<Parsed.Fail>(missing).reply
        assertEquals(400, reply.status)
        assertEquals(-32020, reply.body!!["error"]!!.jsonObject["code"]!!.jsonPrimitive.int)
        val wrong = server.parse(body, headers("MCP-Protocol-Version" to "2026-07-28", "Mcp-Method" to "tools/call", "Mcp-Name" to "view"))
        assertIs<Parsed.Fail>(wrong)
        val wrongVersion = server.parse(body, headers("MCP-Protocol-Version" to "2025-11-25", "Mcp-Method" to "tools/call", "Mcp-Name" to "exec"))
        assertIs<Parsed.Ok>(wrongVersion)
        val mismatch = server.parse(body.replace("2026-07-28", "2099-01-01"), headers("MCP-Protocol-Version" to "2026-07-28", "Mcp-Method" to "tools/call", "Mcp-Name" to "exec"))
        assertIs<Parsed.Fail>(mismatch)
    }

    @Test fun base64NameHeaderDecoded() {
        assertEquals("exec", McpServer.decodeHeaderValue("=?base64?ZXhlYw==?=", recordInputFailure = {}))
        assertNull(McpServer.decodeHeaderValue("bad\nvalue", recordInputFailure = {}))
    }

    @Test fun unsupportedVersion() {
        val p = server.parse(modern("tools/list").replace("2026-07-28", "1900-01-01"), headers("MCP-Protocol-Version" to "1900-01-01", "Mcp-Method" to "tools/list"))
        val reply = assertIs<Parsed.Fail>(p).reply
        assertEquals(400, reply.status)
        val error = reply.body!!["error"]!!.jsonObject
        assertEquals(-32022, error["code"]!!.jsonPrimitive.int)
        assertEquals("1900-01-01", error["data"]!!.jsonObject["requested"]!!.jsonPrimitive.content)
    }

    @Test fun toolCallWithProgress() = runTest {
        val body = """{"jsonrpc":"2.0","id":7,"method":"tools/call","params":{"name":"exec","arguments":{"cmd":"ls"},"_meta":{"progressToken":"p1","io.modelcontextprotocol/protocolVersion":"2026-07-28"}}}"""
        val req = assertIs<Parsed.Ok>(server.parse(body, headers("MCP-Protocol-Version" to "2026-07-28", "Mcp-Method" to "tools/call", "Mcp-Name" to "exec"))).request
        assertTrue(server.streams(req))
        val notes = mutableListOf<JsonObject>()
        val reply = server.execute(req, principal) { notes += it }
        assertEquals("exec:ls", reply.body!!["result"]!!.jsonObject["content"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content)
        assertEquals("notifications/progress", notes.single()["method"]!!.jsonPrimitive.content)
    }

    @Test fun aClientThatInitializesCanCallTools() = runTest {
        val init = """{"jsonrpc":"2.0","id":0,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"claude-ai","version":"1"}}}"""
        val req = assertIs<Parsed.Ok>(server.parse(init, headers())).request
        val result = server.execute(req, principal, null).body!!["result"]!!.jsonObject
        assertEquals("2025-06-18", result["protocolVersion"]!!.jsonPrimitive.content)
        assertNull(result["resultType"])

        val note = assertIs<Parsed.Ok>(server.parse("""{"jsonrpc":"2.0","method":"notifications/initialized"}""", headers("MCP-Protocol-Version" to "2025-06-18"))).request
        assertEquals(202, server.execute(note, principal, null).status)

        val call = """{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"view","arguments":{}}}"""
        val callReq = assertIs<Parsed.Ok>(server.parse(call, headers("MCP-Protocol-Version" to "2025-06-18"))).request
        assertEquals(200, server.execute(callReq, principal, null).status)

        val ping = assertIs<Parsed.Ok>(server.parse("""{"jsonrpc":"2.0","id":3,"method":"ping"}""", headers("MCP-Protocol-Version" to "2025-06-18"))).request
        assertEquals(200, server.execute(ping, principal, null).status)
    }

    @Test fun unknownToolIsInvalidParams() = runTest {
        val body = modern("tools/call", """"name":"nope","arguments":{}""")
        val req = assertIs<Parsed.Ok>(server.parse(body, headers("MCP-Protocol-Version" to "2026-07-28", "Mcp-Method" to "tools/call", "Mcp-Name" to "nope"))).request
        val reply = server.execute(req, principal, null)
        assertEquals(-32602, reply.body!!["error"]!!.jsonObject["code"]!!.jsonPrimitive.int)
    }

    @Test fun unknownMethodModernIs404() = runTest {
        val req = assertIs<Parsed.Ok>(server.parse(modern("foo/bar"), headers("MCP-Protocol-Version" to "2026-07-28", "Mcp-Method" to "foo/bar"))).request
        assertEquals(404, server.execute(req, principal, null).status)
    }

    @Test fun batchRejected() {
        assertIs<Parsed.Fail>(server.parse("[]", headers()))
        assertIs<Parsed.Fail>(server.parse("{nope", headers()))
    }

    @Test fun guidesFollowEachConnectionAndRecheckBeforeReturningBytes() = runTest {
        val contract = receptor.core.protocol.ProtocolFiles.getObject("mcp-skills.json")
        assertEquals(Protocol.MODERN, contract.getValue("protocolVersion").jsonPrimitive.content)
        assertEquals(SkillResources.EXTENSION, contract.getValue("extension").jsonPrimitive.content)
        assertEquals(SkillResources.MIME_TYPE, contract.getValue("mimeType").jsonPrimitive.content)
        val file = receptor.core.skills.Guide.parse("basics", "---\nname: receptor-basics\ndescription: Start here.\n---\n\nHello.\n".toByteArray())
        assertEquals(file.uri, contract.getValue("topics").jsonObject.getValue(file.topic).jsonPrimitive.content)
        var allowed = true
        var revoke = false
        val host = McpServer(echo, "receptor", "test", { "Start" }, inputFailures::add, SkillResources {
            if (!allowed || it.connectionId != principal.connectionId) emptyList()
            else listOf(file).also { if (revoke) allowed = false }
        })
        suspend fun request(method: String, uri: String? = null, who: Principal = principal): JsonObject {
            val params = if (uri == null) "" else """"uri":"$uri""""
            val parsed = host.parse(modern(method, params), headers(
                "MCP-Protocol-Version" to Protocol.MODERN, "Mcp-Method" to method, "Mcp-Name" to uri.orEmpty(),
            ))
            return host.execute(assertIs<Parsed.Ok>(parsed).request, who, null).body!!
        }
        val caps = request("server/discover").getValue("result").jsonObject.getValue("capabilities").jsonObject
        assertTrue("resources" in caps && SkillResources.EXTENSION in caps.getValue("extensions").jsonObject)
        val methods = contract.getValue("methods").jsonArray.map { it.jsonPrimitive.content }
        assertEquals(listOf("skills/list", "skills/get", "resources/list", "resources/read"), methods)
        for (method in methods) {
            val reply = request(method, if (method.endsWith("/list")) null else file.uri).getValue("result").jsonObject
            assertEquals(JsonPrimitive(0), reply["ttlMs"])
            assertEquals(JsonPrimitive("private"), reply["cacheScope"])
            assertEquals(JsonPrimitive("complete"), reply["resultType"])
        }
        val entry = request("skills/list").getValue("result").jsonObject.getValue("skills").jsonArray.single().jsonObject
        assertEquals(entry, request("skills/get", file.uri).getValue("result").jsonObject["skill"])
        val metadata = entry.getValue("resources").jsonArray.single().jsonObject
        val body = request("resources/read", file.uri).getValue("result").jsonObject.getValue("contents").jsonArray.single().jsonObject
        val text = body.getValue("text").jsonPrimitive.content
        assertEquals(file.text, text)
        assertEquals(JsonPrimitive("sha256:" + receptor.core.sha256Hex(text)), metadata["digest"])
        assertEquals(JsonPrimitive(text.toByteArray().size), metadata["size"])
        val other = principal.copy(connectionId = "other")
        assertTrue(request("skills/list", who = other).getValue("result").jsonObject.getValue("skills").jsonArray.isEmpty())
        val missing = request("skills/get", file.uri + "/extra").getValue("error")
        assertEquals(JsonPrimitive(Protocol.INVALID_PARAMS), missing.jsonObject["code"])
        assertEquals(missing, request("skills/get", file.uri, other)["error"])
        revoke = true
        assertEquals(missing, request("resources/read", file.uri)["error"])
        assertTrue(request("resources/list").getValue("result").jsonObject.getValue("resources").jsonArray.isEmpty())
    }
}
