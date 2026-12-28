package app.receptor.broker.activity

import app.receptor.broker.activity.items.ActivityItemLook
import app.receptor.broker.activity.items.ActivityItemReading
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ActivityItemReadingTest {
    private val found = ActivityItemReading.Found(ActivityItemLook.FILE, "Lease 2027.pdf", "PDF", opening = null)

    @Test fun `a file that changed or can't be found is no longer the shared version`() {
        assertTrue(found.copy(isChanged = true).isSharedVersionGone)
        assertTrue(ActivityItemReading.Missing(ActivityItemLook.FILE).isSharedVersionGone)
    }

    @Test fun `an unchanged file, or one that can't be read right now, may still be shared`() {
        assertFalse(found.isSharedVersionGone)
        assertFalse(ActivityItemReading.Unreadable(ActivityItemLook.FILE).isSharedVersionGone)
    }
}
