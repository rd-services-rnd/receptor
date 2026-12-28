package receptor.server.mcp

import receptor.server.TemporaryHomes
import receptor.shell.FrontHomes

import receptor.shell.Shell
import receptor.shell.ShellConfig
import receptor.core.testIds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.audit.ExecAuditDetail
import receptor.core.mcp.Principal
import receptor.core.mcp.ToolContext
import receptor.core.mcp.ToolName
import receptor.core.mcp.ToolResult
import receptor.core.wire.ExecMode
import receptor.server.files.JvmImageCodec
import java.io.File
import java.util.Collections
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ToolAuditTest : TemporaryHomes() {
    private val home: File = createTestFolder("receptor-audit")
    private val shell = Shell(ShellConfig("/bin/sh", home, File(home, "tmp"), "/usr/bin:/bin"), ids = testIds()) {}
    private val ctx = ToolContext(Principal("k", "c", "T", "g", ExecMode.SHELL), "T") {}
    private val outcomes: MutableList<String> = Collections.synchronizedList(mutableListOf())

    private fun tools(admission: ToolAdmission = ToolAdmission.Recorded, shell: Shell = this.shell) = ReceptorTools(ReceptorProcessRunner(), object : ToolAudit {
        override suspend fun record(principal: Principal, tool: ToolName, detail: String, outcome: String) { outcomes += outcome }
        override suspend fun recordBeforeRunning(principal: Principal, tool: ToolName, detail: String, outcome: String): ToolAdmission {
            if (admission == ToolAdmission.Recorded) outcomes += outcome
            return admission
        }
    }, RecordingCallGrants(), JvmImageCodec, CoroutineScope(Dispatchers.IO), frontHomes = FrontHomes(home), sandboxes = ShellSandboxes(shell, home, File(home, "tmp")), recordInputFailure = {}, ids = testIds())

    private fun args(vararg p: Pair<String, Any>) = JsonObject(p.associate { (k, v) ->
        k to when (v) { is Boolean -> JsonPrimitive(v); else -> JsonPrimitive(v.toString()) }
    })

    @Test fun aBackgroundJobIsReportedBeforeItStartsAndWhenItEnds() = runTest {
        val r = tools().call("exec", args("cmd" to "true", "background" to true), ctx)
        val id = r.structured!!.jsonObject["job_id"]!!.jsonPrimitive.content
        val deadline = System.currentTimeMillis() + 10_000
        while (ExecAuditDetail.JOB_ENDED !in outcomes && System.currentTimeMillis() < deadline) Thread.sleep(50)
        assertEquals(listOf(ExecAuditDetail.JOB_STARTING, ExecAuditDetail.buildJobOutcome(id), ExecAuditDetail.JOB_ENDED), outcomes.toList())
    }

    @Test fun nothingRunsWhenTheBrokerCantRecordIt() = runTest {
        val refusing = tools(admission = ToolAdmission.NotRecorded)
        for (background in listOf(false, true)) {
            val r = refusing.call("exec", args("cmd" to "touch ran", "background" to background), ctx)
            assertTrue(r.isError)
            assertTrue(r.content.toString().contains("didn't run"))
        }
        File(home, "notes.txt").writeText("hello")
        val viewed = refusing.call("view", args("path" to "notes.txt"), ctx)
        assertTrue(viewed.isError)
        assertFalse(viewed.content.toString().contains("hello"))
        Thread.sleep(300)
        assertFalse(File(home, "ran").exists())
        assertEquals(emptyList(), outcomes.toList())
    }

    @Test fun aViewTheBrokerRefusesReturnsItsRefusalAndShowsNothing() = runTest {
        File(home, "notes.txt").writeText("hello")
        val refusal = "receptor: declined: Sam said no on the phone.\nhint: Don't retry. Ask Sam what they'd like instead.\n"
        val viewed = tools(admission = ToolAdmission.Refused(refusal)).call("view", args("path" to "notes.txt"), ctx)
        assertTrue(viewed.isError)
        assertEquals(ToolResult.text(refusal, isError = true), viewed)
        assertFalse(viewed.content.toString().contains("hello"))
    }

    @Test fun aBackgroundJobThatFailsToStartIsReportedEnded() = runTest {
        val broken = Shell(ShellConfig("/bin/sh", home, File(home, "tmp"), "/usr/bin:/bin", setsid = "/nonexistent/setsid"), ids = testIds()) {}
        assertTrue(tools(shell = broken).call("exec", args("cmd" to "true", "background" to true), ctx).isError)
        assertEquals(listOf(ExecAuditDetail.JOB_STARTING, ExecAuditDetail.JOB_ENDED), outcomes.toList())
    }
}
