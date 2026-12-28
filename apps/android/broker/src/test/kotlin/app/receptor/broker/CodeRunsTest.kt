package app.receptor.broker

import app.receptor.broker.sandbox.CodeRuns
import kotlinx.coroutines.runBlocking
import receptor.core.mcp.CallEnvironment
import receptor.core.sandbox.CodeRunRequest
import receptor.core.sandbox.SandboxAssignment
import receptor.core.sandbox.SandboxRun
import receptor.core.sandbox.SandboxSlot
import receptor.core.sandbox.SandboxTrigger
import receptor.server.mcp.SandboxStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class CodeRunsTest {
    private val runs = CodeRuns()
    private val value = SandboxAssignment(SandboxSlot.OFFLINE1, 42, "home")
    private val trigger = SandboxTrigger("alarm", "{}")
    private val job = SandboxRun("pwd", "/home", 5000, true, CallEnvironment("private", "client", "id"), trigger)
    private var closed = 0
    private var stopped = 0
    private val attach = Closeable { closed++ }

    private fun stream() = SandboxStream("result".byteInputStream(), ByteArrayOutputStream()) { stopped++ }

    @Test fun backgroundTriggerKeepsTheAttachmentUntilTheStreamEndsAndOmitsCredentials() = runBlocking {
        val active = runs.start(value, job, true, { true }, attach) {
            assertEquals(CodeRunRequest("pwd", "/home", 5000, true, trigger, true).toJson(), it)
            stream()
        }
        assertNotNull(active)
        assertEquals(0, closed)
        active.close()
        active.close()
        assertEquals(1, closed)
        assertEquals(1, stopped)
    }

    @Test fun revocationDuringLaunchClosesTheLateStream() = runBlocking {
        assertNull(runs.start(value, job, false, { true }, attach) {
            runs.closeWhere { it == value }
            stream()
        })
        assertEquals(1, closed)
        assertEquals(1, stopped)
    }

    @Test fun losingThePinEndsOnlyTheAffectedRun() = runBlocking {
        var approved = true
        val first = runs.start(value, job, false, { approved }, attach) { stream() }
        val second = runs.start(value.copy(id = "other"), job, false, { true }, attach) { stream() }
        approved = false
        runs.closeObsolete()
        assertEquals(1, stopped)
        assertNotNull(first).close()
        assertNotNull(second).close()
        assertEquals(2, stopped)
        assertEquals(2, closed)
    }

    @Test fun refusalAndFailureBothCloseTheAttachment() = runBlocking {
        assertNull(runs.start(value, job, false, { true }, attach) { null })
        assertFailsWith<IllegalStateException> { runs.start(value, job, false, { true }, attach) { error("failed") } }
        assertEquals(2, closed)
    }
}
