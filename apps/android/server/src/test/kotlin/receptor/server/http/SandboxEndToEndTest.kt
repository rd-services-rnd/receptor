package receptor.server.http

import receptor.core.files.FrontHome
import receptor.shell.FrontHomes
import receptor.core.testIds
import receptor.core.wire.ExecMode
import io.ktor.client.statement.bodyAsText
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.ReceptorJson
import receptor.core.mcp.McpServer
import receptor.core.policy.Taint
import receptor.server.files.JvmImageCodec
import receptor.server.mcp.ReceptorTools
import receptor.server.mcp.RecordingCallGrants
import receptor.server.mcp.ReceptorProcessRunner
import receptor.server.mcp.ToolDefs
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SandboxEndToEndTest : EndToEndFixture() {
    private val refusingGrants = RecordingCallGrants().apply {
        refusal = receptor.core.wire.CallGrantReply.buildRefused(receptor.core.sandbox.NoSandbox.buildRefusal("Sam", "Claude Code"))
    }
    private val noSandboxMcp = McpServer(
        ReceptorTools(ReceptorProcessRunner(), audit = { p, t, d, o -> audit += "${p.connectionId} ${t.key} $d $o" }, grants = refusingGrants, scope = jobScope, images = JvmImageCodec, frontHomes = FrontHomes(home), sandboxes = sandboxes, recordInputFailure = inputFailures::add, ids = testIds()),
        "receptor", "test", ToolDefs::instructions, inputFailures::add,
    )

    @Test fun aCodeRunningConnectionsExecRunsInItsSandboxAndNeverInTheFront() = app {
        val token = signIn()
        val r = client.exec(token, "echo from the sandbox")
        assertEquals(0, r["structuredContent"]!!.jsonObject["exit_code"]!!.jsonPrimitive.int)
        val slot = sandboxes.runs.single().first
        assertEquals(receptor.core.sandbox.SandboxSlot.OFFLINE1, slot)
        assertEquals("from the sandbox\n", r["structuredContent"]!!.jsonObject["output"]!!.jsonPrimitive.content)
        assertTrue(audit.any { it.endsWith("exit 0") })
    }

    @Test fun aCodeRunningConnectionsBackgroundJobRunsInItsSandbox() = app {
        val token = signIn()
        val esc = ReceptorJson.encodeToString(kotlinx.serialization.json.JsonPrimitive.serializer(), kotlinx.serialization.json.JsonPrimitive("echo job"))
        val r = json(client.mcp(token, "tools/call", """"name":"exec","arguments":{"cmd":$esc,"background":true}""", "exec").bodyAsText())["result"]!!.jsonObject
        val id = r["structuredContent"]!!.jsonObject["job_id"]!!.jsonPrimitive.content
        assertTrue(sandboxes.runs.single().second.background)
        val deadline = System.currentTimeMillis() + 10_000
        while (audit.none { it.endsWith(" ended") } && System.currentTimeMillis() < deadline) Thread.sleep(50)
        assertTrue(audit.any { it.endsWith(" job $id") })
        assertTrue(audit.any { it.endsWith(" ended") })
    }

    @Test fun aCodeRunningConnectionsViewReadsItsSandbox() = app {
        val token = signIn()
        File(home, "notes.txt").writeText("in the sandbox\n")
        val r = client.view(token, "notes.txt")
        assertTrue(r.toString().contains("in the sandbox"), r.toString())
        assertEquals(listOf(receptor.core.sandbox.SandboxSlot.OFFLINE1), sandboxes.views.toList())
        assertTrue(audit.any { it.endsWith(" view ${home.path}/notes.txt ok") }, audit.toString())
    }

    @Test fun aSandboxViewRefusesAPathOutsideItsRoots() = app {
        val token = signIn()
        val path = home.parentFile.path
        val refused = client.view(token, path)
        assertTrue(refused.getValue("isError").jsonPrimitive.boolean)
        assertEquals("Can't show $path: view only shows files in your home, your tmp folder and shared storage.",
            refused.getValue("content").jsonArray.single().jsonObject.getValue("text").jsonPrimitive.content)
        assertEquals(listOf(receptor.core.sandbox.SandboxSlot.OFFLINE1), sandboxes.views.toList())
    }

    @Test fun aConnectionWithoutCodeRunsItsReceptorCommandInTheFrontAndNeverInASandbox() = app(receptorOnlyMcp) {
        callerExecMode = ExecMode.RECEPTOR
        val token = signIn()
        assertEquals(0, client.exec(token, "receptor status")["structuredContent"]!!.jsonObject["exit_code"]!!.jsonPrimitive.int)
        assertTrue(sandboxes.runs.isEmpty())
    }

    @Test fun aViewOutsideTheCallersRootsIsRefusedWithoutReportingOrTainting() = app(receptorOnlyMcp) {
        callerExecMode = ExecMode.RECEPTOR
        val first = signIn()
        val firstId = auth.connections().single().id
        val firstHome = FrontHomes(home).getFolders(FrontHome.parse(firstId)).home
        val second = signIn()
        val secondId = auth.connections().single { it.id != firstId }.id

        assertEquals(0, client.exec(first, "receptor status --out report.txt").getValue("structuredContent").jsonObject.getValue("exit_code").jsonPrimitive.int)
        val path = File(firstHome, "report.txt").path
        val refused = client.view(second, path)
        assertTrue(refused.getValue("isError").jsonPrimitive.boolean)
        assertEquals(emptyList(), audit.filter { it.startsWith("$secondId view ") })
        assertFalse(sessions.of(secondId).tainted)
        assertEquals("Can't show $path: view only shows files in your home, your tmp folder and shared storage.",
            refused.getValue("content").jsonArray.single().jsonObject.getValue("text").jsonPrimitive.content)

        assertFalse(sessions.of(firstId).tainted)
        assertTrue(client.view(first, "~/report.txt").toString().contains("private report"))
        assertEquals(listOf("$firstId view $path ok"), audit.filter { it.startsWith("$firstId view ") })
        assertTrue(sessions.of(firstId).tainted)
        assertEquals(Taint.ViewedFile, sessions.of(firstId).lastTaint)
    }

    @Test fun aCodeRunningConnectionWithNoSandboxIsRefusedWithNoSandbox() = app(noSandboxMcp) {
        val token = signIn()
        val r = client.exec(token, "touch ${File(home, "ran").path}")
        assertTrue(r["isError"]!!.jsonPrimitive.boolean)
        val s = r["structuredContent"]!!.jsonObject
        assertEquals(69, s["exit_code"]!!.jsonPrimitive.int)
        assertEquals(
            "receptor: no-sandbox: No sandbox is available for Claude Code.\nhint: Sam can check Settings → Modules in Receptor and install any missing sandbox APKs.\n",
            s["output"]!!.jsonPrimitive.content,
        )
        assertTrue(sandboxes.runs.isEmpty())
        assertTrue(!File(home, "ran").exists())
        assertTrue(audit.last().endsWith(" refused: no-sandbox"))
    }
}
