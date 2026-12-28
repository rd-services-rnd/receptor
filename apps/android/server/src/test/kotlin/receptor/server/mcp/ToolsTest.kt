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
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.mcp.Principal
import receptor.core.mcp.ToolName
import receptor.core.mcp.ToolContext
import receptor.server.files.JvmImageCodec
import receptor.server.files.safeName
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ToolsTest : TemporaryHomes() {
    private val inputFailures = mutableListOf<String>()
    private val home: File = createTestFolder("receptor-tools")
    private val shell = Shell(ShellConfig("/bin/sh", home, File(home, "tmp"), "/usr/bin:/bin"), ids = testIds()) {}
    private var busy = 0
    private val grants = RecordingCallGrants()
    private val sandboxes = ShellSandboxes(shell, home, File(home, "tmp"))
    private val tools = ReceptorTools(ReceptorProcessRunner(), { _, _, _, _ -> }, grants, JvmImageCodec, CoroutineScope(Dispatchers.IO), object : Busy {
        override fun begin() { synchronized(this) { busy++ } }
        override fun end() { synchronized(this) { busy-- } }
    }, FrontHomes(home), sandboxes = sandboxes, recordInputFailure = inputFailures::add, ids = testIds())
    private val ctx = ToolContext(Principal("k", "c", "T", "g", receptor.core.wire.ExecMode.SHELL), "T") {}

    private fun args(vararg p: Pair<String, Any>) = JsonObject(p.associate { (k, v) ->
        k to when (v) { is Int -> JsonPrimitive(v); is Boolean -> JsonPrimitive(v); else -> JsonPrimitive(v.toString()) }
    })

    @Test fun execGetsAGrantForTheCallThatEndsWithTheCall() = runTest {
        tools.call("exec", args("cmd" to "true", "timeout_s" to 30), ctx)
        assertEquals("rc_call1", sandboxes.runs.single().second.call.grant)
        assertEquals(listOf("rc_call1" to 90_000L), grants.created)
        assertEquals(listOf("rc_call1"), grants.deleted)
        assertEquals(emptyList(), grants.extended)
    }

    @Test fun aCallHeldForTheOwnerKeepsExtendingItsGrant() = runTest {
        val asking = object : ToolAudit {
            override suspend fun record(principal: Principal, tool: ToolName, detail: String, outcome: String) = Unit
            override suspend fun waiting(connectionId: String, callId: String?): String? = "Waiting for the owner"
        }
        val held = ReceptorTools(ReceptorProcessRunner(), asking, grants, images = JvmImageCodec, frontHomes = FrontHomes(home), sandboxes = sandboxes, recordInputFailure = inputFailures::add, ids = testIds())
        held.call("exec", args("cmd" to "sleep 6", "timeout_s" to 30), ctx)
        assertEquals(listOf("rc_call1" to 90_000L), grants.created)
        assertTrue(grants.extended.isNotEmpty())
        assertTrue(grants.extended.all { it == "rc_call1" to 90_000L })
        assertEquals(listOf("rc_call1"), grants.deleted)
    }

    @Test fun aCallTheBrokerGivesNoGrantDoesNotRun() = runTest {
        val refusing = object : CallGrantIssuer {
            override suspend fun createCallGrant(principal: Principal, lifetimeMs: Long): receptor.core.wire.CallGrantReply = throw java.io.IOException("unknown or closed connection")
            override suspend fun extendCallGrant(grant: String, lifetimeMs: Long) = Unit
            override suspend fun deleteCallGrant(grant: String) = Unit
        }
        val noGrants = ReceptorTools(ReceptorProcessRunner(), { _, _, _, _ -> }, refusing, JvmImageCodec, CoroutineScope(Dispatchers.IO), frontHomes = FrontHomes(home), sandboxes = sandboxes, recordInputFailure = inputFailures::add, ids = testIds())
        for (background in listOf(false, true)) {
            val r = noGrants.call("exec", args("cmd" to "touch ran", "background" to background), ctx)
            assertTrue(r.isError)
            assertTrue(r.content.toString().contains("didn't run"))
        }
        assertFalse(File(home, "ran").exists())
        assertEquals(listOf("Exec grant creation failed", "Exec grant creation failed"), inputFailures)
    }

    @Test fun aBackgroundJobsGrantEndsWhenTheJobEnds() = runTest {
        val r = tools.call("exec", args("cmd" to "sleep 1; printf done", "background" to true, "timeout_s" to 30), ctx)
        val id = r.structured!!.jsonObject["job_id"]!!.jsonPrimitive.content
        assertEquals(listOf("rc_call1" to 90_000L), grants.created)
        assertEquals(emptyList(), grants.deleted)
        val deadline = System.currentTimeMillis() + 10_000
        while (grants.deleted.isEmpty() && System.currentTimeMillis() < deadline) Thread.sleep(50)
        assertEquals(listOf("rc_call1"), grants.deleted)
        assertEquals("rc_call1", sandboxes.runs.single().second.call.grant)
        assertEquals("done", File(home, ".receptor/jobs/$id/log").readText())
    }

    @Test fun aBackgroundJobThatFailsToStartEndsItsGrantAndBusyMark() = runTest {
        val broken = Shell(ShellConfig("/bin/sh", home, File(home, "tmp"), "/usr/bin:/bin", setsid = "/nonexistent/setsid"), ids = testIds()) {}
        val failing = ReceptorTools(ReceptorProcessRunner(), { _, _, _, _ -> }, grants, JvmImageCodec, CoroutineScope(Dispatchers.IO), object : Busy {
            override fun begin() { synchronized(this) { busy++ } }
            override fun end() { synchronized(this) { busy-- } }
        }, FrontHomes(home), sandboxes = ShellSandboxes(broken, home, File(home, "tmp")), recordInputFailure = inputFailures::add, ids = testIds())
        val r = failing.call("exec", args("cmd" to "true", "background" to true), ctx)
        assertTrue(r.isError)
        assertEquals(69, r.structured!!.jsonObject["exit_code"]!!.jsonPrimitive.int)
        assertEquals(listOf("rc_call1"), grants.deleted)
        assertEquals(0, busy)
    }

    @Test fun aCodeRunningCallRunsInItsSandboxWithItsCallEnvironment() = runTest {
        tools.call("exec", args("cmd" to "true", "timeout_s" to 30, "cwd" to "/tmp"), ctx)
        val (slot, run) = sandboxes.runs.single()
        assertEquals(receptor.core.sandbox.SandboxSlot.OFFLINE1, slot)
        assertEquals("true", run.cmd)
        assertEquals("/tmp", run.cwd)
        assertEquals(30_000L, run.timeoutMs)
        assertEquals(receptor.core.mcp.CallEnvironment("rc_call1", "T", run.call.call), run.call)
    }

    @Test fun aCodeRunningCallWithoutASandboxIsRefusedWithNoSandbox() = runTest {
        grants.refusal = receptor.core.wire.CallGrantReply.buildRefused(receptor.core.sandbox.NoSandbox.buildRefusal("Sam", "T"))
        val r = tools.call("exec", args("cmd" to "touch ran"), ctx)
        assertTrue(r.isError)
        assertEquals(69, r.structured!!.jsonObject["exit_code"]!!.jsonPrimitive.int)
        assertTrue(r.structured!!.jsonObject["output"]!!.jsonPrimitive.content.startsWith("receptor: no-sandbox: "))
        assertFalse(File(home, "ran").exists())
        assertTrue(sandboxes.runs.isEmpty())
    }

    @Test fun aSandboxThatDoesNotAnswerIsUnavailable() = runTest {
        val gone = ReceptorTools(ReceptorProcessRunner(), { _, _, _, _ -> }, grants, JvmImageCodec, frontHomes = FrontHomes(home),
            sandboxes = ShellSandboxes(shell, home, File(home, "tmp"), installed = emptySet()), recordInputFailure = inputFailures::add, ids = testIds())
        val r = gone.call("exec", args("cmd" to "touch ran"), ctx)
        assertEquals(69, r.structured!!.jsonObject["exit_code"]!!.jsonPrimitive.int)
        assertFalse(File(home, "ran").exists())
        assertEquals(listOf("rc_call1"), grants.deleted)
    }

    @Test fun backgroundJobWritesItsFiles() = runTest {
        val r = tools.call("exec", args("cmd" to "echo out; sleep 1; exit 4", "background" to true), ctx)
        val id = r.structured!!.jsonObject["job_id"]!!.jsonPrimitive.content
        val dir = File(home, ".receptor/jobs/$id")
        assertTrue(File(dir, "pid").exists())
        val exit = File(dir, "exit")
        val deadline = System.currentTimeMillis() + 10_000
        while (!exit.exists() && System.currentTimeMillis() < deadline) Thread.sleep(100)
        assertEquals("4", exit.readText())
        assertEquals("out\n", File(dir, "log").readText())
        Thread.sleep(200)
        assertEquals(0, busy)
    }

    @Test fun backgroundJobTimesOut() = runTest {
        val r = tools.call("exec", args("cmd" to "sleep 30", "background" to true, "timeout_s" to 1), ctx)
        val id = r.structured!!.jsonObject["job_id"]!!.jsonPrimitive.content
        val exit = File(home, ".receptor/jobs/$id/exit")
        val deadline = System.currentTimeMillis() + 10_000
        while (!exit.exists() && System.currentTimeMillis() < deadline) Thread.sleep(100)
        assertEquals("124", exit.readText())
    }

    @Test fun aWaitingBackgroundJobIsHeldWithoutHoldingAnUnrelatedJob() = kotlinx.coroutines.runBlocking {
        val waitingCall = java.util.concurrent.atomic.AtomicReference<String?>(null)
        val startedCalls = java.util.concurrent.CopyOnWriteArrayList<String>()
        val audit = object : ToolAudit {
            override suspend fun record(principal: Principal, tool: ToolName, detail: String, outcome: String) {
                if (outcome == receptor.core.audit.ExecAuditDetail.JOB_STARTING) {
                    val callId = receptor.core.ReceptorJson.parseToJsonElement(detail).jsonObject[receptor.core.audit.ExecAuditDetail.CALL]!!.jsonPrimitive.content
                    startedCalls += callId
                    waitingCall.compareAndSet(null, callId)
                }
            }

            override suspend fun waiting(connectionId: String, callId: String?): String? =
                if (callId != null && callId == waitingCall.get()) "Waiting for the owner" else null
        }
        val scopedTools = ReceptorTools(
            ReceptorProcessRunner(),
            audit,
            grants,
            JvmImageCodec,
            CoroutineScope(Dispatchers.IO),
            frontHomes = FrontHomes(home),
            sandboxes = sandboxes,
            recordInputFailure = inputFailures::add,
            ids = testIds(),
        )
        val heldReply = scopedTools.call("exec", args("cmd" to "sleep 30", "background" to true, "timeout_s" to 1), ctx)
        val heldId = heldReply.structured!!.jsonObject["job_id"]!!.jsonPrimitive.content
        val otherReply = scopedTools.call("exec", args("cmd" to "sleep 30", "background" to true, "timeout_s" to 1), ctx)
        val otherId = otherReply.structured!!.jsonObject["job_id"]!!.jsonPrimitive.content

        val heldExit = File(home, ".receptor/jobs/$heldId/exit")
        val otherExit = File(home, ".receptor/jobs/$otherId/exit")
        val deadline = System.currentTimeMillis() + 5_000
        while (!otherExit.exists() && System.currentTimeMillis() < deadline) Thread.sleep(50)
        assertEquals("124", otherExit.readText())
        assertFalse(heldExit.exists())

        waitingCall.set(null)
        val heldDeadline = System.currentTimeMillis() + 5_000
        while (!heldExit.exists() && System.currentTimeMillis() < heldDeadline) Thread.sleep(50)
        assertEquals("124", heldExit.readText())
        assertEquals(2, startedCalls.size)
        assertTrue(grants.extended.isNotEmpty())
        assertTrue(grants.extended.all { it.first == grants.created.first().first })
    }

    @Test fun viewText() = runTest {
        File(home, "notes.txt").writeText((1..500).joinToString("\n") { "line $it" })
        val r = tools.call("view", args("path" to "notes.txt", "lines" to "10-12"), ctx)
        val text = r.content.single()["text"]!!.jsonPrimitive.content
        assertTrue(text.startsWith("line 10\nline 11\nline 12\n"), text)
        assertTrue(text.contains("lines=\"13-212\""))
        assertTrue(r.structured!!.jsonObject["more"]!!.jsonPrimitive.boolean)
    }

    @Test fun viewImageDownscaledAndCropped() = runTest {
        val img = BufferedImage(4000, 3000, BufferedImage.TYPE_INT_RGB)
        ImageIO.write(img, "png", File(home, "big.png"))
        val r = tools.call("view", args("path" to "big.png"), ctx)
        assertEquals("image", r.content[0]["type"]!!.jsonPrimitive.content)
        assertEquals(1568, r.structured!!.jsonObject["shown_width"]!!.jsonPrimitive.int)
        val c = tools.call("view", args("path" to "big.png", "crop" to "100,100,400,300"), ctx)
        assertEquals(400, c.structured!!.jsonObject["shown_width"]!!.jsonPrimitive.int)
    }

    @Test fun viewRefusesBinaryAndMissing() = runTest {
        File(home, "blob.bin").writeBytes(ByteArray(100) { 0 })
        assertTrue(tools.call("view", args("path" to "blob.bin"), ctx).isError)
        assertTrue(tools.call("view", args("path" to "/nope/none"), ctx).isError)
    }

    @Test fun safeNames() {
        assertEquals("passwd", safeName("../../etc/passwd"))
        assertEquals("evil_name.txt", safeName(".evil;name.txt"))
        assertTrue(safeName(null).startsWith("upload-"))
    }

    @Test fun timeLimitDoesntRunWhileTheOwnerIsAsked() = kotlinx.coroutines.runBlocking {
        val held = shell.run("sleep 2; echo done", emptyMap(), timeoutMs = 1_000, held = { true })
        kotlin.test.assertFalse(held.timedOut)
        kotlin.test.assertEquals("done", held.output.trim())
        val notHeld = shell.run("sleep 3", emptyMap(), timeoutMs = 1_000)
        kotlin.test.assertTrue(notHeld.timedOut)
    }
}
