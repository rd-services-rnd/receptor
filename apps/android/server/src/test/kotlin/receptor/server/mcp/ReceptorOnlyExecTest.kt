package receptor.server.mcp

import receptor.server.TemporaryHomes
import receptor.core.files.FrontHome
import receptor.shell.ExecResult
import receptor.shell.FrontHomes

import receptor.shell.Shell
import receptor.shell.ShellConfig
import receptor.core.mcp.ToolName
import receptor.core.testIds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.mcp.Principal
import receptor.core.mcp.ToolContext
import receptor.core.mcp.ToolResult
import receptor.core.wire.ExecMode
import receptor.server.files.JvmImageCodec
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ReceptorOnlyExecTest : TemporaryHomes() {
    private val inputFailures = mutableListOf<String>()
    private val home: File = createTestFolder("receptor-only")
    private val frontHomes = FrontHomes(home)
    private val folders get() = frontHomes.getFolders(FrontHome.parse(ctx.principal.connectionId))
    private val tmp = File(home, "tmp")
    private val receptor = FakeReceptor.write(createTestFolder("receptor-lib"))
    private val records = mutableListOf<String>()
    private val grants = RecordingCallGrants()
    private val sandboxShell = Shell(ShellConfig("/bin/sh", home, tmp, "/usr/bin:/bin"), ids = testIds()) {}
    private val sandboxes = ShellSandboxes(sandboxShell, home, tmp)
    private val tools = ReceptorTools(
        ReceptorProcessRunner(receptor), { _, _, _, outcome -> records += outcome }, grants, JvmImageCodec, CoroutineScope(Dispatchers.IO),
        frontHomes = frontHomes, sandboxes = sandboxes, recordInputFailure = inputFailures::add, ids = testIds(),
    )
    private val ctx = ToolContext(Principal("k", "c", "Claude", "g", ExecMode.RECEPTOR), "T") {}

    private suspend fun exec(vararg p: Pair<String, Any>): ToolResult = tools.call("exec", JsonObject(p.associate { (k, v) ->
        k to when (v) { is Boolean -> JsonPrimitive(v); is Int -> JsonPrimitive(v); else -> JsonPrimitive(v.toString()) }
    }), ctx)

    private fun ToolResult.output() = structured!!.jsonObject["output"]!!.jsonPrimitive.content

    private fun ToolResult.exitCode() = structured!!.jsonObject["exit_code"]!!.jsonPrimitive.int

    @Test fun theRunnerGetsTheExactArgumentsAndTheHeredocAsStandardInput() = runTest {
        val r = exec("cmd" to "receptor batch --why 'You asked' <<'EOF'\nsms send Sam \"\$5\"\nEOF")
        assertEquals(0, r.exitCode())
        assertTrue(r.output().startsWith("[batch][--why][You asked]\n"), r.output())
        assertTrue(r.output().endsWith("stdin:sms send Sam \"\$5\"\n"), r.output())
        assertEquals(listOf("started", "exit 0"), records)
    }

    @Test fun withoutAHeredocStandardInputIsEmpty() = runTest {
        assertTrue(exec("cmd" to "receptor status").output().endsWith("stdin:"))
    }

    @Test fun cwdIsIgnored() = runTest {
        val elsewhere = createTestFolder("elsewhere")
        val output = exec("cmd" to "receptor status", "cwd" to elsewhere.absolutePath).output()
        assertTrue(output.contains("cwd:${folders.home.canonicalPath}\n") || output.contains("cwd:${folders.home.absolutePath}\n"), output)
    }

    @Test fun aPipeIsRefusedWithNoShellAndNothingRuns() = runTest {
        val r = exec("cmd" to "receptor status | jq .")
        assertEquals(77, r.exitCode())
        assertTrue(r.isError)
        assertEquals("receptor: no-shell: `|` can't be used here.", r.output().lines().first())
        assertFalse(r.output().contains("stdin:"))
        assertEquals(listOf("refused: no-shell"), records)
        assertEquals(grants.created.map { it.first }, grants.deleted.toList())
    }

    @Test fun aCallWhoseGrantRunsCodeRunsInItsSandboxAndNeverInTheFront() = runTest {
        val coding = ToolContext(Principal("k", "c", "Claude", "g", ExecMode.SHELL), "T") {}
        val r = tools.call("exec", JsonObject(mapOf("cmd" to JsonPrimitive("echo in sandbox | tr a-z A-Z"))), coding)
        assertEquals(0, r.exitCode())
        assertEquals("IN SANDBOX\n", r.output())
        assertEquals("echo in sandbox | tr a-z A-Z", sandboxes.runs.single().second.cmd)
        assertEquals(grants.created.map { it.first }, grants.deleted.toList())
    }

    @Test fun aCallWithoutCodeNeverReachesASandbox() = runTest {
        assertEquals(0, exec("cmd" to "receptor status").exitCode())
        assertTrue(sandboxes.runs.isEmpty())
    }

    @Test fun backgroundIsRefusedWithNoShell() = runTest {
        val r = exec("cmd" to "receptor status", "background" to true)
        assertEquals(77, r.exitCode())
        assertEquals("receptor: no-shell: `background` can't be used here.", r.output().lines().first())
        assertEquals(listOf("refused: no-shell"), records)
        assertFalse(File(home, ".receptor/jobs").exists())
    }

    @Test fun theExecToolSaysThereIsNoShell() {
        val exec = tools.tools(ctx.principal).first()
        assertEquals("Run a receptor command on the phone", exec.title)
        assertTrue(exec.description.contains("There is no shell"), exec.description)
        assertFalse(exec.description.contains("sh -c"), exec.description)
    }


    @Test fun aTimeoutStopsTheCommand() = runTest {
        val slow = File(receptor.parentFile, "slow").apply { writeText("#!/bin/sh\nexec /bin/sleep 30\n"); setExecutable(true) }
        val slowTools = ReceptorTools(ReceptorProcessRunner(slow), { _, _, _, _ -> }, grants, images = JvmImageCodec, frontHomes = frontHomes, recordInputFailure = inputFailures::add, ids = testIds())
        val r = slowTools.call("exec", JsonObject(mapOf("cmd" to JsonPrimitive("receptor status"), "timeout_s" to JsonPrimitive(1))), ctx)
        assertEquals(124, r.structured!!.jsonObject["exit_code"]!!.jsonPrimitive.int)
    }

    @Test fun aCustomRunnerReceivesTheParsedCommandEnvironmentAndCallbacks() = runTest {
        val runs = mutableListOf<ReceptorRun>()
        val progress = mutableListOf<String>()
        var wasHeld = false
        val runner = ReceptorRunner { run, onTick, held ->
            runs += run
            wasHeld = held()
            onTick(5_000L)
            ExecResult(0, "ok\n", truncated = false, outputPath = null, durationMs = 12L, timedOut = false)
        }
        val audit = object : ToolAudit {
            override suspend fun record(principal: Principal, tool: ToolName, detail: String, outcome: String) = Unit
            override suspend fun waiting(connectionId: String, callId: String?): String? = "Waiting for the owner"
        }
        val customTools = ReceptorTools(runner, audit, grants, JvmImageCodec, frontHomes = frontHomes, recordInputFailure = inputFailures::add, ids = testIds())
        val progressContext = ToolContext(ctx.principal, ctx.clientName) { progress += it }
        val r = customTools.call("exec", JsonObject(mapOf(
            "cmd" to JsonPrimitive("receptor batch --why 'Check' <<'EOF'\nstatus\nEOF"),
            "timeout_s" to JsonPrimitive(15),
        )), progressContext)
        assertEquals(0, r.exitCode())
        val captured = runs.single()
        assertEquals(folders.home, captured.folders.home)
        assertEquals(folders.tmp, captured.folders.tmp)
        assertEquals(listOf("batch", "--why", "Check"), captured.argv)
        assertEquals("status\n", captured.stdin)
        assertEquals("rc_call1", captured.environment.grant)
        assertEquals("Claude", captured.environment.client)
        assertEquals(10, captured.environment.call.length)
        assertEquals(ctx.principal, captured.principal)
        assertEquals(15_000L, captured.timeoutMs)
        assertTrue(wasHeld)
        assertEquals(listOf("Waiting for the owner (5 s)"), progress)
        assertEquals(listOf("rc_call1" to 75_000L), grants.extended)
        assertEquals(listOf("rc_call1"), grants.deleted)
    }
}
