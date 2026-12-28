package receptor.core.remote

import java.security.KeyPair
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class RemoteNarrowingCheckTest {
    private val relay = P256TestSigner.newKeyPair()
    private val phone = RelayPhoneId.parse("0123456789ab")
    private val key = RelayNarrowKey.parse(P256TestSigner.toBuiltInText(relay))

    private fun sign(pair: KeyPair, phoneId: RelayPhoneId, seq: Long, narrowing: RemoteNarrowing) = P256TestSigner.sign(pair, phoneId, seq, narrowing)

    private fun refusal(verdict: RemoteNarrowingCheck.Verdict) = assertIs<RemoteNarrowingCheck.Verdict.Refuse>(verdict).refusal

    @Test fun `a narrowing the relay signed for this phone with a newer sequence is applied`() {
        val revoke = RemoteNarrowing.RevokeConnection(ConnectionRef.parse("abcd2345"))
        for (narrowing in listOf(RemoteNarrowing.Pause, revoke, RemoteNarrowing.DisconnectAll)) {
            assertEquals(RemoteNarrowingCheck.Verdict.Apply(11, narrowing), RemoteNarrowingCheck.check(sign(relay, phone, 11, narrowing), phone, key, StoredRemoteSeq.Applied(10)))
        }
    }

    @Test fun `a narrowing signed by another key is refused`() {
        val signed = sign(P256TestSigner.newKeyPair(), phone, 11, RemoteNarrowing.Pause)
        assertEquals(RemoteNarrowingCheck.Refusal.BAD_SIGNATURE, refusal(RemoteNarrowingCheck.check(signed, phone, key, StoredRemoteSeq.NoneApplied)))
    }

    @Test fun `a signature moved onto another kind, ref, sequence or phone is refused`() {
        val revoke = sign(relay, phone, 11, RemoteNarrowing.RevokeConnection(ConnectionRef.parse("abcd2345")))
        val moved = listOf(
            SignedNarrowing(11, RemoteNarrowing.DisconnectAll, revoke.signature),
            SignedNarrowing(11, RemoteNarrowing.RevokeConnection(ConnectionRef.parse("wxyz6789")), revoke.signature),
            SignedNarrowing(12, revoke.narrowing, revoke.signature),
        )
        for (signed in moved) assertEquals(RemoteNarrowingCheck.Refusal.BAD_SIGNATURE, refusal(RemoteNarrowingCheck.check(signed, phone, key, StoredRemoteSeq.NoneApplied)))
        assertEquals(RemoteNarrowingCheck.Refusal.BAD_SIGNATURE, refusal(RemoteNarrowingCheck.check(revoke, RelayPhoneId.parse("ba9876543210"), key, StoredRemoteSeq.NoneApplied)))
    }

    @Test fun `a corrupted, zero, all-ones or high-S signature is refused`() {
        val signed = sign(relay, phone, 11, RemoteNarrowing.Pause)
        val flipped = signed.signature.copyOf().also { it[0] = (it[0].toInt() xor 1).toByte() }
        val zero = ByteArray(64)
        val high = ByteArray(64) { 0xff.toByte() }
        for (signature in listOf(flipped, zero, high, P256TestSigner.toHighS(signed.signature))) {
            assertEquals(RemoteNarrowingCheck.Refusal.BAD_SIGNATURE, refusal(RemoteNarrowingCheck.check(SignedNarrowing(11, RemoteNarrowing.Pause, signature), phone, key, StoredRemoteSeq.NoneApplied)))
        }
    }

    @Test fun `the relay's shared test signature is applied through the check`() {
        val vector = RelayNarrowTestVector
        val signed = SignedNarrowing(vector.SEQ, vector.NARROWING, Base64.getUrlDecoder().decode(vector.SIGNATURE))
        assertEquals(RemoteNarrowingCheck.Verdict.Apply(vector.SEQ, vector.NARROWING), RemoteNarrowingCheck.check(signed, vector.PHONE, RelayNarrowKey.parse(vector.PUBLIC_KEY), StoredRemoteSeq.NoneApplied))
    }

    @Test fun `a replayed or older sequence is refused even with a good signature`() {
        val signed = sign(relay, phone, 11, RemoteNarrowing.Pause)
        assertEquals(RemoteNarrowingCheck.Refusal.NOT_NEWER, refusal(RemoteNarrowingCheck.check(signed, phone, key, StoredRemoteSeq.Applied(11))))
        assertEquals(RemoteNarrowingCheck.Refusal.NOT_NEWER, refusal(RemoteNarrowingCheck.check(signed, phone, key, StoredRemoteSeq.Applied(12))))
    }

    @Test fun `an unreadable stored sequence refuses even a well-signed narrowing with a high sequence`() {
        val signed = sign(relay, phone, SignedNarrowing.MAX_SEQ, RemoteNarrowing.Pause)
        assertEquals(RemoteNarrowingCheck.Refusal.STORED_SEQ_UNREADABLE, refusal(RemoteNarrowingCheck.check(signed, phone, key, StoredRemoteSeq.Unreadable)))
    }

    @Test fun `with no key built in, or one that can't be read, nothing is applied`() {
        val signed = sign(relay, phone, 11, RemoteNarrowing.Pause)
        assertEquals(RemoteNarrowingCheck.Refusal.NO_KEY_BUILT_IN, refusal(RemoteNarrowingCheck.check(signed, phone, RelayNarrowKey.parse(""), StoredRemoteSeq.NoneApplied)))
        assertEquals(RemoteNarrowingCheck.Refusal.KEY_UNREADABLE, refusal(RemoteNarrowingCheck.check(signed, phone, RelayNarrowKey.Unreadable, StoredRemoteSeq.NoneApplied)))
        assertEquals(RemoteNarrowingCheck.Refusal.NO_VERIFIER, refusal(RemoteNarrowingCheck.check(signed, phone, RelayNarrowKey.NoVerifier, StoredRemoteSeq.NoneApplied)))
    }
}
