package receptor.core.sandbox

import kotlinx.serialization.SerializationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class CodeRunRequestTest {
    @Test fun aRunRoundTripsWithoutACallGrant() {
        val request = CodeRunRequest("ls -la", cwd = "/data/x", timeoutMs = 120_000, background = true, usesEgressProxy = true)
        assertEquals(request, CodeRunRequest.parse(request.toJson()))
        assertEquals(setOf("cmd", "cwd", "timeoutMs", "background", "usesEgressProxy"), jsonKeys(request.toJson()))
    }

    @Test fun aRunNeedsOnlyItsCommandAndTimeLimit() {
        val request = CodeRunRequest.parse("""{"cmd":"ls","timeoutMs":1000}""")
        assertEquals(CodeRunRequest("ls", timeoutMs = 1_000), request)
    }

    @Test fun aRunThatCarriesACallObjectIsRefused() {
        val json = """{"cmd":"ls","timeoutMs":1000,"call":{"grant":"g","client":"c","call":"x"}}"""
        assertFailsWith<IllegalArgumentException> { CodeRunRequest.parse(json) }
        assertFailsWith<IllegalArgumentException> { CodeRunRequest.parse("""{"cmd":"ls","timeoutMs":1000,"call":null}""") }
    }

    @Test fun malformedInputIsRefused() {
        listOf("", "not json", "[]", "null", "\"ls\"", "{}", """{"cmd":"ls"}""", """{"timeoutMs":1000}""", """{"cmd":1,"timeoutMs":1000}""", """{"cmd":"ls","timeoutMs":"soon"}""", """{"cmd":"ls","timeoutMs":1000""")
            .forEach { assertFailsWith<IllegalArgumentException>(it) { CodeRunRequest.parse(it) } }
        assertFailsWith<SerializationException> { CodeRunRequest.parse("""{"cmd":"ls"}""") }
    }

    @Test fun anEmptyCommandOrABadTimeLimitIsRefused() {
        assertFailsWith<IllegalArgumentException> { CodeRunRequest.parse(CodeRunRequest("", timeoutMs = 1_000).toJson()) }
        assertFailsWith<IllegalArgumentException> { CodeRunRequest.parse(CodeRunRequest("ls", timeoutMs = 0).toJson()) }
        assertFailsWith<IllegalArgumentException> { CodeRunRequest.parse(CodeRunRequest("ls", timeoutMs = SandboxLaunch.MAX_TIMEOUT_MS + 1).toJson()) }
        assertEquals(SandboxLaunch.MAX_TIMEOUT_MS, CodeRunRequest.parse(CodeRunRequest("ls", timeoutMs = SandboxLaunch.MAX_TIMEOUT_MS).toJson()).timeoutMs)
    }

    @Test fun aTriggerRunSetsOnlyItsNameAndEvent() {
        val request = CodeRunRequest("bash ~/bin/morning.sh", timeoutMs = 60_000, background = true, trigger = SandboxTrigger("morning", """{"type":"cron"}"""))
        assertEquals(request, CodeRunRequest.parse(request.toJson()))
        assertEquals(mapOf("RECEPTOR_TRIGGER" to "morning", "RECEPTOR_EVENT" to """{"type":"cron"}"""), request.toLaunch().variables)
        assertEquals(emptyMap(), CodeRunRequest("ls", timeoutMs = 1_000).toLaunch().variables)
        val tooLong = request.copy(trigger = SandboxTrigger("morning", "x".repeat(SandboxTrigger.MAX_EVENT_CHARS + 1)))
        assertFailsWith<IllegalArgumentException> { CodeRunRequest.parse(tooLong.toJson()) }
    }

    @Test fun aRequestOverTheByteLimitIsRefusedByBytesNotCharacters() {
        val base = CodeRunRequest("", timeoutMs = 1_000).toJson().toByteArray().size
        val fits = CodeRunRequest("x".repeat(CodeSandboxLimits.REQUEST_MAX_BYTES - base), timeoutMs = 1_000).toJson()
        assertEquals(CodeSandboxLimits.REQUEST_MAX_BYTES, fits.toByteArray().size)
        assertEquals(CodeSandboxLimits.REQUEST_MAX_BYTES - base, CodeRunRequest.parse(fits).cmd.length)
        val oneOver = CodeRunRequest("x".repeat(CodeSandboxLimits.REQUEST_MAX_BYTES - base + 1), timeoutMs = 1_000).toJson()
        assertFailsWith<IllegalArgumentException> { CodeRunRequest.parse(oneOver) }
        val fewerCharactersMoreBytes = CodeRunRequest("é".repeat(CodeSandboxLimits.REQUEST_MAX_BYTES / 2), timeoutMs = 1_000).toJson()
        assertFailsWith<IllegalArgumentException> { CodeRunRequest.parse(fewerCharactersMoreBytes) }
    }

    @Test fun theLaunchCarriesTheRequestAndOnlyTheTriggersVariables() {
        val request = CodeRunRequest("ls", "/h", 5_000, background = true, usesEgressProxy = true)
        assertEquals(SandboxLaunch("ls", "/h", 5_000, background = true, variables = emptyMap(), usesEgressProxy = true), request.toLaunch())
        val triggered = request.copy(trigger = SandboxTrigger("morning", """{"type":"cron"}"""))
        assertEquals(mapOf("RECEPTOR_TRIGGER" to "morning", "RECEPTOR_EVENT" to """{"type":"cron"}"""), triggered.toLaunch().variables)
    }

    private fun jsonKeys(json: String) = kotlinx.serialization.json.Json.parseToJsonElement(json).let { (it as kotlinx.serialization.json.JsonObject).keys }
}
