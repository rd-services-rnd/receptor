package receptor.core.remote

sealed interface StoredRemoteSeq {
    data object NoneApplied : StoredRemoteSeq

    data class Applied(val seq: Long) : StoredRemoteSeq

    data object Unreadable : StoredRemoteSeq

    companion object {
        fun parse(stored: String?, recordInputFailure: (String) -> Unit): StoredRemoteSeq {
            if (stored == null) return NoneApplied
            val seq = SignedNarrowing.findSeq(stored) ?: run {
                recordInputFailure("Invalid stored remote seq")
                return Unreadable
            }
            return Applied(seq)
        }

        fun toStored(seq: Long): String = seq.toString()
    }
}
