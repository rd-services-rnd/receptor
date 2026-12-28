package receptor.core.remote

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import receptor.core.ReceptorJson
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class SignedNarrowingTest {
    private val signature = "A".repeat(85) + "Q"

    private fun parse(json: String) = SignedNarrowing.parse(ReceptorJson.parseToJsonElement(json) as JsonObject)

    @Test fun `a signed narrowing is read from its four fields and crosses the wire unchanged`() {
        val read = parse("""{"seq":1763337600123,"kind":"revoke","ref":"abcd2345","signature":"$signature"}""")
        assertEquals(1763337600123, read.seq)
        assertEquals(RemoteNarrowing.RevokeConnection(ConnectionRef.parse("abcd2345")), read.narrowing)
        assertEquals(64, read.signature.size)
        val again = SignedNarrowing.parse(read.toWire())
        assertEquals(read.seq, again.seq)
        assertEquals(read.narrowing, again.narrowing)
        assertContentEquals(read.signature, again.signature)
        assertEquals(signature, (read.toWire()["signature"] as JsonPrimitive).content)
    }

    @Test fun `a narrowing with a missing, extra or wrongly typed field cannot be read`() {
        val bodies = listOf(
            """{"kind":"pause","ref":"","signature":"$signature"}""",
            """{"seq":5,"kind":"pause","ref":"","signature":"$signature","resume":true}""",
            """{"seq":"5","kind":"pause","ref":"","signature":"$signature"}""",
            """{"seq":0,"kind":"pause","ref":"","signature":"$signature"}""",
            """{"seq":-5,"kind":"pause","ref":"","signature":"$signature"}""",
            """{"seq":5.5,"kind":"pause","ref":"","signature":"$signature"}""",
            """{"seq":9007199254740992,"kind":"pause","ref":"","signature":"$signature"}""",
            """{"seq":5,"kind":"resume","ref":"","signature":"$signature"}""",
            """{"seq":5,"kind":"pause","ref":"","signature":"${signature.dropLast(1)}"}""",
            """{"seq":5,"kind":"pause","ref":"","signature":"${signature.dropLast(1)}="}""",
            """{"seq":5,"kind":"pause","ref":"","signature":5}""",
        )
        for (body in bodies) assertFailsWith<IllegalArgumentException>(body) { parse(body) }
    }

    @Test fun `a signature whose last character carries bits past the 64th byte cannot be read`() {
        for (last in listOf("B", "R", "h", "x", "_")) {
            val body = """{"seq":5,"kind":"pause","ref":"","signature":"${signature.dropLast(1)}$last"}"""
            assertFailsWith<IllegalArgumentException>(body) { parse(body) }
        }
    }

    @Test fun `the largest sequence the relay can count to is read`() {
        assertEquals(SignedNarrowing.MAX_SEQ, parse("""{"seq":9007199254740991,"kind":"pause","ref":"","signature":"$signature"}""").seq)
    }
}
