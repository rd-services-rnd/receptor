package receptor.core.wire

import kotlinx.serialization.SerializationException
import receptor.core.sandbox.CodeSandboxLimits
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class CodeCommandHelloTest {
    @Test fun parsesAValidCodeHelloWithAndWithoutCwd() {
        val withCwd = CodeCommandHello.parse("""{"v":1,"op":"cmd","argv":["status","--json"],"cwd":"/home"}""")
        assertEquals(CodeCommandHello(1, "cmd", listOf("status", "--json"), "/home"), withCwd)

        val withoutCwd = CodeCommandHello.parse("""{"v":1,"op":"cmd","argv":[]}""")
        assertEquals(CodeCommandHello(1, "cmd", emptyList(), null), withoutCwd)
        assertNull(withoutCwd.cwd)

        val nullCwd = CodeCommandHello.parse("""{"v":1,"op":"cmd","argv":["help"],"cwd":null}""")
        assertEquals(CodeCommandHello(1, "cmd", listOf("help"), null), nullCwd)
    }

    @Test fun roundTripsThroughJsonWithoutNamingTheCaller() {
        val encoded = CodeCommandHello(1, "cmd", listOf("notif", "list"), "/home").toJson()
        assertEquals(CodeCommandHello(1, "cmd", listOf("notif", "list"), "/home"), CodeCommandHello.parse(encoded))
        for (field in CodeCommandHello.CALLER_IDENTITY_FIELDS) {
            assertEquals(false, encoded.contains("\"$field\""))
        }
    }

    @Test fun refusesEveryFieldThatSaysWhoIsCalling() {
        val cases = listOf(
            """{"v":1,"op":"cmd","argv":["status"],"grant":"rc_forged"}""",
            """{"v":1,"op":"cmd","argv":["status"],"grant":null}""",
            """{"v":1,"op":"cmd","argv":["status"],"home":"/other"}""",
            """{"v":1,"op":"cmd","argv":["status"],"call":"forged"}""",
            """{"v":1,"op":"cmd","argv":["status"],"check_local":true}""",
            """{"v":1,"op":"cmd","argv":["status"],"check_local":false}""",
        )
        for (line in cases) {
            assertFailsWith<IllegalArgumentException>(line) { CodeCommandHello.parse(line) }
        }
    }

    @Test fun refusesWrongVersionWrongOpMissingFieldsAndOversizedLine() {
        assertFailsWith<IllegalArgumentException> { CodeCommandHello.parse("""{"v":2,"op":"cmd","argv":[]}""") }
        assertFailsWith<IllegalArgumentException> { CodeCommandHello.parse("""{"v":1,"op":"rpc","argv":[]}""") }
        assertFailsWith<SerializationException> { CodeCommandHello.parse("""{"op":"cmd","argv":[]}""") }
        assertFailsWith<SerializationException> { CodeCommandHello.parse("""{"v":1,"argv":[]}""") }
        assertFailsWith<SerializationException> { CodeCommandHello.parse("""{"v":1,"op":"cmd"}""") }
        assertFailsWith<IllegalArgumentException> { CodeCommandHello.parse("[]") }

        val oversized = """{"v":1,"op":"cmd","argv":["${"x".repeat(CodeSandboxLimits.RUN_FRAME_MAX_BYTES)}"]}"""
        assertFailsWith<IllegalArgumentException> { CodeCommandHello.parse(oversized) }
    }

    @Test fun acceptsAnUnknownMinorField() {
        val parsed = CodeCommandHello.parse("""{"v":1,"op":"cmd","argv":["status"],"future":123}""")
        assertEquals(listOf("status"), parsed.argv)
    }
}
