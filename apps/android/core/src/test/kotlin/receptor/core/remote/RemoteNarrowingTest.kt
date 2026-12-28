package receptor.core.remote

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class RemoteNarrowingTest {
    @Test fun `the dashboard can ask for exactly four narrowings and nothing else`() {
        assertEquals(listOf("pause", "revoke", "disconnect_all", "pause_agent", "sign_out"), RemoteNarrowing.Kind.entries.map { it.wireName })
    }

    @Test fun `a kind that would widen or lift a pause cannot be read`() {
        for (kind in listOf("resume", "resume_agent", "unpause", "connect", "allow", "approve", "mode", "risk.on", "asking.off", "kill", "PAUSE", " pause", "", null)) {
            assertFailsWith<IllegalArgumentException>(kind.toString()) { RemoteNarrowing.parse(kind, null) }
        }
    }

    @Test fun `revoke and agent pause take a connection ref, and it must have the connection id's shape`() {
        assertEquals(RemoteNarrowing.Pause, RemoteNarrowing.parse("pause", ""))
        assertEquals(RemoteNarrowing.DisconnectAll, RemoteNarrowing.parse("disconnect_all", null))
        assertEquals(RemoteNarrowing.RevokeConnection(ConnectionRef.parse("abcd2345")), RemoteNarrowing.parse("revoke", "abcd2345"))
        assertEquals(RemoteNarrowing.PauseAgent(ConnectionRef.parse("abcd2345")), RemoteNarrowing.parse("pause_agent", "abcd2345"))
        assertFailsWith<IllegalArgumentException> { RemoteNarrowing.parse("pause", "abcd2345") }
        assertFailsWith<IllegalArgumentException> { RemoteNarrowing.parse("disconnect_all", "abcd2345") }
        for (ref in listOf(null, "", "ABCD", "a b", "abc/def", "a".repeat(33), "abcd\n")) {
            assertFailsWith<IllegalArgumentException>(ref.toString()) { RemoteNarrowing.parse("revoke", ref) }
            assertFailsWith<IllegalArgumentException>(ref.toString()) { RemoteNarrowing.parse("pause_agent", ref) }
        }
    }

    @Test fun `the signed statement names the relay, the purpose, the phone, the sequence, the kind and the ref, one per line`() {
        val phone = RelayPhoneId.parse("0123456789ab")
        assertEquals("receptor-relay-v1\nnarrow\n0123456789ab\n43\npause_agent\nabcd2345",
            NarrowStatement.build(phone, 43, RemoteNarrowing.PauseAgent(ConnectionRef.parse("abcd2345"))).toString(Charsets.UTF_8))
        assertEquals("receptor-relay-v1\nnarrow\n0123456789ab\n42\nrevoke\nabcd2345",
            NarrowStatement.build(phone, 42, RemoteNarrowing.RevokeConnection(ConnectionRef.parse("abcd2345"))).toString(Charsets.UTF_8))
        assertEquals("receptor-relay-v1\nnarrow\n0123456789ab\n7\npause\n", NarrowStatement.build(phone, 7, RemoteNarrowing.Pause).toString(Charsets.UTF_8))
        assertEquals("receptor-relay-v1\nnarrow\n0123456789ab\n8\ndisconnect_all\n", NarrowStatement.build(phone, 8, RemoteNarrowing.DisconnectAll).toString(Charsets.UTF_8))
    }

    @Test fun `a relay phone id is twelve lowercase hex characters`() {
        assertEquals("0123456789ab", RelayPhoneId.parse("0123456789ab").value)
        for (raw in listOf(null, "", "0123456789AB", "0123456789a", "0123456789abc", "0123456789ag")) {
            assertFailsWith<IllegalArgumentException>(raw.toString()) { RelayPhoneId.parse(raw) }
        }
    }
}
