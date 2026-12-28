package receptor.core.approval

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WaitingMatchTest {
    @Test fun holdsOnlyTheMatchingCallWhenRequestsCarryACallId() {
        val requests = listOf(WaitingRequest("conn-1", "call-a"))
        assertTrue(WaitingMatch.isWaiting(requests, "conn-1", "call-a"))
        assertFalse(WaitingMatch.isWaiting(requests, "conn-1", "call-b"))
        assertFalse(WaitingMatch.isWaiting(requests, "conn-2", "call-a"))
    }

    @Test fun holdsUnattributedRequestsAndConnectionWideLookups() {
        val unattributed = listOf(WaitingRequest("conn-1", ""))
        assertTrue(WaitingMatch.isWaiting(unattributed, "conn-1", "call-a"))
        assertFalse(WaitingMatch.isWaiting(unattributed, "conn-2", "call-a"))

        val attributed = listOf(WaitingRequest("conn-1", "call-a"))
        assertTrue(WaitingMatch.isWaiting(attributed, "conn-1", null))
        assertTrue(WaitingMatch.isWaiting(attributed, "conn-1", ""))
    }
}
