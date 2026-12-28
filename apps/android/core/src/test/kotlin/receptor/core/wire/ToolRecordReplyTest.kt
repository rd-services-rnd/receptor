package receptor.core.wire

import receptor.core.policy.Policy
import kotlin.test.Test
import kotlin.test.assertTrue

class ToolRecordReplyTest {
    @Test fun theShellWaitsLongerForARecordThanTheOwnerHasToAnswerARequest() {
        assertTrue(ToolRecordReply.WAIT_MS > Policy.ASK_TIMEOUT_MS)
    }

    @Test fun recordedAndRefusedRepliesRoundTrip() {
        for (reply in listOf(ToolRecordReply.Recorded, ToolRecordReply.Refused("Request declined"))) {
            kotlin.test.assertEquals(reply, ToolRecordReply.parse(reply.toWire()))
        }
    }

    @Test fun malformedRepliesHaveNoRecord() {
        for (json in listOf("null", "false", "[]", "{}", """"true"""", """{"refusal":null}""", """{"refusal":3}""")) {
            kotlin.test.assertNull(ToolRecordReply.parse(receptor.core.ReceptorJson.parseToJsonElement(json)))
        }
    }
}
