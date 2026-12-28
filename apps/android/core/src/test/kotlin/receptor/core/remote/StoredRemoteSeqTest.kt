package receptor.core.remote

import kotlin.test.Test
import kotlin.test.assertEquals

class StoredRemoteSeqTest {
    @Test fun `no stored sequence means none applied, and a stored one reads back as written`() {
        val log = mutableListOf<String>()
        assertEquals(StoredRemoteSeq.NoneApplied, StoredRemoteSeq.parse(null, log::add))
        assertEquals(StoredRemoteSeq.Applied(1763337600123L), StoredRemoteSeq.parse(StoredRemoteSeq.toStored(1763337600123L), log::add))
        assertEquals(StoredRemoteSeq.Applied(SignedNarrowing.MAX_SEQ), StoredRemoteSeq.parse(StoredRemoteSeq.toStored(SignedNarrowing.MAX_SEQ), log::add))
        assertEquals(emptyList(), log)
    }

    @Test fun `a stored sequence that isn't a positive count the relay could send is unreadable and leaves one log line`() {
        val rows = listOf("", " ", "0", "-1", "+1", "01", "x", "bad", "1.5", " 12", "12 ", "9007199254740992", "9223372036854775808")
        for (stored in rows) {
            val log = mutableListOf<String>()
            assertEquals(StoredRemoteSeq.Unreadable, StoredRemoteSeq.parse(stored, log::add), stored)
            assertEquals(listOf("Invalid stored remote seq"), log, stored)
        }
    }
}
