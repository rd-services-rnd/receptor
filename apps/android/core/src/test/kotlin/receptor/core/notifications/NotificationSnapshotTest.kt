package receptor.core.notifications

import kotlin.test.Test
import kotlin.test.assertEquals

class NotificationSnapshotTest {
    @Test fun `each request and trigger has its own notification id, and the unlock notice names the agent twice`() {
        val inputs = listOf("", "Aa", "BB", "日本語", "line\nnext", "\"\\") + (0 until 256).map { "request-$it" }
        for (input in inputs) {
            assertEquals(input.hashCode(), NotificationIds.request(input))
            assertEquals("trigger$input".hashCode(), NotificationIds.trigger(input))
            val notice = UnlockNotice.build(input)
            assertEquals("$input needs the phone unlocked", notice.title)
            assertEquals("Unlock it to let $input carry on. Nothing else happens until you do.", notice.text)
        }
        assertEquals(41, NotificationIds.UNLOCK)
        assertEquals(120_000L, UnlockNotice.WAIT_MS)
    }
}
