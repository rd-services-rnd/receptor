package receptor.core.wire

import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class WaitingReplyTest {
    @Test fun nothingWaitingReadsAsNothingWaiting() {
        assertNull(WaitingReply.parse(WaitingReply.toWire(null)))
    }

    @Test fun aWaitingRequestReadsAsItsText() {
        assertEquals("Asking Sam to send a text", WaitingReply.parse(WaitingReply.toWire("Asking Sam to send a text")))
    }

    @Test fun aReplyThatIsNotTextIsNothingWaiting() {
        assertNull(WaitingReply.parse(JsonPrimitive(true)))
        assertNull(WaitingReply.parse(JsonPrimitive(5)))
    }
}
