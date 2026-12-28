package receptor.core.remote

object RemoteNarrowingCheck {
    sealed interface Verdict {
        data class Apply(val seq: Long, val narrowing: RemoteNarrowing) : Verdict

        data class Refuse(val refusal: Refusal) : Verdict
    }

    enum class Refusal(val logEvent: String) {
        NO_KEY_BUILT_IN("Remote narrowing refused: no relay key built in"),
        KEY_UNREADABLE("Remote narrowing refused: built-in relay key unreadable"),
        NO_VERIFIER("Remote narrowing refused: no P-256 verifier on this phone"),
        BAD_SIGNATURE("Remote narrowing refused: signature does not verify"),
        NOT_NEWER("Remote narrowing refused: sequence not above the last applied"),
        STORED_SEQ_UNREADABLE("Remote narrowing refused: stored sequence unreadable"),
    }

    fun check(signed: SignedNarrowing, phoneId: RelayPhoneId, key: RelayNarrowKey, lastApplied: StoredRemoteSeq): Verdict {
        val builtIn = when (key) {
            RelayNarrowKey.NotBuiltIn -> return Verdict.Refuse(Refusal.NO_KEY_BUILT_IN)
            RelayNarrowKey.Unreadable -> return Verdict.Refuse(Refusal.KEY_UNREADABLE)
            RelayNarrowKey.NoVerifier -> return Verdict.Refuse(Refusal.NO_VERIFIER)
            is RelayNarrowKey.BuiltIn -> key
        }
        if (!builtIn.isSignedBy(NarrowStatement.build(phoneId, signed.seq, signed.narrowing), signed.signature)) return Verdict.Refuse(Refusal.BAD_SIGNATURE)
        when (lastApplied) {
            StoredRemoteSeq.Unreadable -> return Verdict.Refuse(Refusal.STORED_SEQ_UNREADABLE)
            is StoredRemoteSeq.Applied -> if (signed.seq <= lastApplied.seq) return Verdict.Refuse(Refusal.NOT_NEWER)
            StoredRemoteSeq.NoneApplied -> Unit
        }
        return Verdict.Apply(signed.seq, signed.narrowing)
    }
}
