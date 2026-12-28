package receptor.server.mcp

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.mcp.ParsedRequest
import receptor.core.mcp.Principal
import receptor.core.mcp.RequestOperation
import receptor.core.wire.ExecMode
import receptor.server.http.EndToEndFixture
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FirstCallTest : EndToEndFixture() {
    @Test fun bothHandshakesAndExecFollowTheCurrentConnectionMode() = runTest {
        for (mode in listOf(ExecMode.RECEPTOR, ExecMode.SHELL, ExecMode.RECEPTOR)) {
            val caller = Principal("connection", "client", "agent", "grant", mode)
            suspend fun result(method: String, op: RequestOperation) = run {
                val modern = method != "initialize"
                val version = if (modern) "2026-07-28" else "2025-03-26"
                val request = ParsedRequest(JsonPrimitive(1), method, op, version, modern)
                mcp.execute(request, caller, null).body!!.getValue("result").jsonObject
            }
            val initialized = result("initialize", RequestOperation.Initialize("2025-03-26"))
            val discovery = result("server/discover", RequestOperation.Discover)
            val listing = result("tools/list", RequestOperation.ListTools)
            val tools = listing.getValue("tools").jsonArray.map { it.jsonObject }
            assertEquals(listOf("exec", "view"), tools.map { it.getValue("name").jsonPrimitive.content })
            assertEquals(initialized["instructions"], discovery["instructions"])
            for (response in listOf(discovery, listing)) {
                assertEquals(JsonPrimitive(0), response["ttlMs"])
                assertEquals(JsonPrimitive("private"), response["cacheScope"])
            }
            for (text in listOf(initialized.getValue("instructions"), tools.first().getValue("description"))) {
                val words = text.jsonPrimitive.content
                assertTrue(words.contains("Android"))
                assertTrue(words.indexOf("receptor skill") in 0 until words.indexOf("receptor help"))
                assertEquals(mode == ExecMode.SHELL, "fresh shell" in words)
                assertEquals(mode == ExecMode.RECEPTOR, "one Receptor command" in words)
            }
        }
    }
}
