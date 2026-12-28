package app.receptor.broker

import kotlin.test.Test
import kotlin.test.assertEquals

class RequestReceiverTest {
    @Test fun `clears the notification even when the request is no longer open`() {
        val cleared = mutableListOf<String>()
        RequestReceiver.declineAndClear(
            id = "orphaned-1",
            answerDecline = { false },
            clearNotification = { cleared += it },
        )
        assertEquals(listOf("orphaned-1"), cleared)
    }

    @Test fun `declines an open request and clears its notification`() {
        val events = mutableListOf<String>()
        RequestReceiver.declineAndClear(
            id = "open-1",
            answerDecline = { events += "answer:$it"; true },
            clearNotification = { events += "clear:$it" },
        )
        assertEquals(listOf("answer:open-1", "clear:open-1"), events)
    }
}
