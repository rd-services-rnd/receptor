package receptor.core.cli

import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals

class TimesTest {
    private val melbourne = ZoneId.of("Australia/Melbourne")

    @Test fun offsetDateTime() {
        assertEquals(1794229200000L, Times.since("2026-11-10T00:00+11:00", now = 0L, zone = melbourne, recordInputFailure = {}))
    }

    @Test fun localFormsStillWork() {
        assertEquals(Times.since("2026-11-10T00:00+11:00", now = 0L, zone = melbourne, recordInputFailure = {}), Times.since("2026-11-10", now = 0L, zone = melbourne, recordInputFailure = {}))
        assertEquals(Times.since("2026-11-10T00:00+11:00", now = 0L, zone = melbourne, recordInputFailure = {}), Times.since("2026-11-10T00:00", now = 0L, zone = melbourne, recordInputFailure = {}))
        assertEquals(1000L, Times.since("2026-01-01T00:00:01Z", now = 0L, zone = ZoneId.of("UTC"), recordInputFailure = {}).let { it - Times.since("2026-01-01T00:00:00Z", now = 0L, zone = ZoneId.of("UTC"), recordInputFailure = {}) })
    }

    @Test fun shortTextKeepsStatusFormats() {
        assertEquals("59s", Times.toShortText(59_999))
        assertEquals("1m", Times.toShortText(60_000))
        assertEquals("59m", Times.toShortText(3_599_999))
        assertEquals("1h 0m", Times.toShortText(3_600_000))
        assertEquals("23h 59m", Times.toShortText(86_399_999))
        assertEquals("1d 0h", Times.toShortText(86_400_000))
        assertEquals("2d 3h", Times.toShortText(2 * 86_400_000L + 3 * 3_600_000L))
    }
}
