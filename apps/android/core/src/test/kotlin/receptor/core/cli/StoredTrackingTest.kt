package receptor.core.cli

import receptor.core.prefs.StoredTracking
import kotlin.test.Test
import kotlin.test.assertEquals

class StoredTrackingTest {
    @Test fun storedTrackingRequiresAtLeastOneMinute() {
        for (stored in listOf(null, "")) assertEquals(StoredTracking.Off, StoredTracking.parse(stored) { error(it) })
        for (interval in listOf(60_000L, Long.MAX_VALUE)) {
            assertEquals(StoredTracking.Every(interval), StoredTracking.parse(interval.toString()) { error(it) })
        }
        for (stored in listOf(" ", "bad", "-1", "0", "+1", "01", " 60000", "60000 ", "59999", Long.MIN_VALUE.toString(), "9223372036854775808")) {
            val events = mutableListOf<String>()
            assertEquals(StoredTracking.Invalid, StoredTracking.parse(stored, events::add))
            assertEquals(listOf("Invalid stored tracking interval"), events)
        }
    }
}
