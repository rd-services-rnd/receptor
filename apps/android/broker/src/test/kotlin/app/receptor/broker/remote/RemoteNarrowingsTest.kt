package app.receptor.broker.remote

import app.receptor.broker.BrokerSourceTree
import receptor.core.audit.AuditAction
import receptor.core.remote.ConnectionRef
import receptor.core.remote.NarrowResult
import receptor.core.remote.P256TestSigner
import receptor.core.remote.RelayNarrowKey
import receptor.core.remote.RelayPhoneId
import receptor.core.remote.RemoteNarrowing
import receptor.core.remote.RemoteNarrowingCheck
import receptor.core.remote.SignedNarrowing
import receptor.core.remote.StoredRemoteSeq
import java.security.KeyPair
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RemoteNarrowingsTest {
    private val relay: KeyPair = P256TestSigner.newKeyPair()
    private val phone = RelayPhoneId.parse("0123456789ab")
    private val builtIn = RelayNarrowKey.parse(P256TestSigner.toBuiltInText(relay))

    private class FakeSeqStore(var last: StoredRemoteSeq = StoredRemoteSeq.NoneApplied) : RemoteSeqStore {
        override fun getLastApplied() = last
        override fun saveLastAppliedSeq(seq: Long) { last = StoredRemoteSeq.Applied(seq) }
    }

    private class FakeDoors : NarrowingDoors {
        val acts = mutableListOf<String>()
        override fun pause(action: AuditAction) { acts += "pause ${action.key}" }
        override fun pauseAgent(ref: ConnectionRef, action: AuditAction) { acts += "pause_agent ${ref.value} ${action.key}" }
        override fun signOut(ref: ConnectionRef) { acts += "sign_out ${ref.value} signin.ended" }
        override fun revoke(ref: ConnectionRef, action: AuditAction) { acts += "revoke ${ref.value} ${action.key}" }
        override fun disconnectAll(action: AuditAction) { acts += "disconnect_all ${action.key}" }
    }

    private fun sign(seq: Long, narrowing: RemoteNarrowing, pair: KeyPair = relay): SignedNarrowing = P256TestSigner.sign(pair, phone, seq, narrowing)

    private fun build(key: RelayNarrowKey = builtIn, seq: FakeSeqStore = FakeSeqStore(), doors: FakeDoors = FakeDoors(), log: MutableList<String> = mutableListOf()) =
        RemoteNarrowings(key, seq, doors, log::add)

    @Test fun `each verified narrowing goes through its own door, is recorded under its remote action and raises the stored sequence`() {
        val seq = FakeSeqStore(StoredRemoteSeq.Applied(10))
        val doors = FakeDoors()
        val narrowings = build(seq = seq, doors = doors)
        assertEquals(NarrowResult.APPLIED, narrowings.verifyAndApply(phone, sign(11, RemoteNarrowing.Pause)))
        assertEquals(NarrowResult.APPLIED, narrowings.verifyAndApply(phone, sign(12, RemoteNarrowing.RevokeConnection(ConnectionRef.parse("abcd2345")))))
        assertEquals(NarrowResult.APPLIED, narrowings.verifyAndApply(phone, sign(13, RemoteNarrowing.PauseAgent(ConnectionRef.parse("abcd2345")))))
        assertEquals(NarrowResult.APPLIED, narrowings.verifyAndApply(phone, sign(14, RemoteNarrowing.parse("sign_out", "abcd2345"))))
        assertEquals(NarrowResult.APPLIED, narrowings.verifyAndApply(phone, sign(20, RemoteNarrowing.DisconnectAll)))
        assertEquals(listOf("pause remote.pause", "revoke abcd2345 remote.revoke", "pause_agent abcd2345 remote.pause_agent", "sign_out abcd2345 signin.ended", "disconnect_all remote.disconnect_all"), doors.acts)
        assertEquals(StoredRemoteSeq.Applied(20), seq.last)
    }

    @Test fun `a replayed narrowing is dropped with one log line and changes nothing`() {
        val seq = FakeSeqStore()
        val doors = FakeDoors()
        val log = mutableListOf<String>()
        val narrowings = build(seq = seq, doors = doors, log = log)
        val pause = sign(5, RemoteNarrowing.Pause)
        assertEquals(NarrowResult.APPLIED, narrowings.verifyAndApply(phone, pause))
        assertEquals(NarrowResult.REFUSED, narrowings.verifyAndApply(phone, pause))
        assertEquals(NarrowResult.REFUSED, narrowings.verifyAndApply(phone, sign(4, RemoteNarrowing.DisconnectAll)))
        assertEquals(listOf("pause remote.pause"), doors.acts)
        assertEquals(StoredRemoteSeq.Applied(5), seq.last)
        assertEquals(List(2) { RemoteNarrowingCheck.Refusal.NOT_NEWER.logEvent }, log)
    }

    @Test fun `a bad signature or a narrowing for another phone is dropped with one log line`() {
        val seq = FakeSeqStore()
        val doors = FakeDoors()
        val log = mutableListOf<String>()
        val narrowings = build(seq = seq, doors = doors, log = log)
        val other = P256TestSigner.newKeyPair()
        assertEquals(NarrowResult.REFUSED, narrowings.verifyAndApply(phone, sign(5, RemoteNarrowing.Pause, other)))
        assertEquals(NarrowResult.REFUSED, narrowings.verifyAndApply(RelayPhoneId.parse("ba9876543210"), sign(6, RemoteNarrowing.DisconnectAll)))
        assertEquals(emptyList(), doors.acts)
        assertEquals(StoredRemoteSeq.NoneApplied, seq.last)
        assertEquals(List(2) { RemoteNarrowingCheck.Refusal.BAD_SIGNATURE.logEvent }, log)
    }

    @Test fun `with no key built in, no narrowing applies and each one leaves the same log line`() {
        val doors = FakeDoors()
        val log = mutableListOf<String>()
        val narrowings = build(key = RelayNarrowKey.parse(""), doors = doors, log = log)
        assertEquals(NarrowResult.REFUSED, narrowings.verifyAndApply(phone, sign(5, RemoteNarrowing.Pause)))
        assertEquals(NarrowResult.REFUSED, narrowings.verifyAndApply(phone, sign(6, RemoteNarrowing.DisconnectAll)))
        assertEquals(emptyList(), doors.acts)
        assertEquals(List(2) { "Remote narrowing refused: no relay key built in" }, log)
    }

    @Test fun `with an unreadable stored sequence, every narrowing is refused with one log line and the row is left alone`() {
        val seq = FakeSeqStore(StoredRemoteSeq.Unreadable)
        val doors = FakeDoors()
        val log = mutableListOf<String>()
        val narrowings = build(seq = seq, doors = doors, log = log)
        assertEquals(NarrowResult.REFUSED, narrowings.verifyAndApply(phone, sign(5, RemoteNarrowing.Pause)))
        assertEquals(NarrowResult.REFUSED, narrowings.verifyAndApply(phone, sign(SignedNarrowing.MAX_SEQ, RemoteNarrowing.DisconnectAll)))
        assertEquals(emptyList(), doors.acts)
        assertEquals(StoredRemoteSeq.Unreadable, seq.last)
        assertEquals(List(2) { RemoteNarrowingCheck.Refusal.STORED_SEQ_UNREADABLE.logEvent }, log)
    }

    @Test fun `a signed narrowing only pauses or disconnects, and nothing under remote can turn an ability on`() {
        assertEquals(
            setOf(AuditAction.REMOTE_PAUSE, AuditAction.REMOTE_PAUSE_AGENT, AuditAction.REMOTE_REVOKE, AuditAction.REMOTE_DISCONNECT_ALL, AuditAction.SIGNIN_ENDED),
            RemoteNarrowing.Kind.entries.map { it.auditAction }.toSet(),
        )
        val sources = BrokerSourceTree.remote.listFiles()
        assertTrue(sources.any { it.name == "BrokerNarrowingDoors.kt" })
        val abilityWriters = listOf("AbilitySwitches", "setAbility", "SetAbility", "AgentAbility", "UseMode", "askPhoneSwitch", "ABILITY_ON", "OwnerPermissions", "saveAgent", "resumeFromOwner")
        val found = sources.flatMap { file -> abilityWriters.filter { it in file.readText() }.map { "${file.name}: $it" } }
        assertEquals(emptyList(), found)
    }
}
