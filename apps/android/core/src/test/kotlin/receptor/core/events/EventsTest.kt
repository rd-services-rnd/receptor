package receptor.core.events

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EventsTest {
    private val zone = ZoneId.of("Australia/Melbourne")
    private fun at(s: String) = ZonedDateTime.of(java.time.LocalDateTime.parse(s), zone)

    @Test fun cronNext() {
        assertEquals(at("2026-10-15T08:00"), Cron.parse("0 8 * * *").next(at("2026-10-14T08:00")))
        assertEquals(at("2026-10-14T08:15"), Cron.parse("*/15 * * * *").next(at("2026-10-14T08:01")))
        assertEquals(at("2026-10-19T09:30"), Cron.parse("30 9 * * mon").next(at("2026-10-14T10:00")))
        assertEquals(at("2026-10-16T18:00"), Cron.parse("0 18 * * mon-fri").next(at("2026-10-15T18:00")))
        assertEquals(at("2027-01-01T00:00"), Cron.parse("0 0 1 jan *").next(at("2026-10-14T00:00")))
        assertEquals(at("2026-10-19T07:00"), Cron.parse("0 7 * * 1").next(at("2026-10-18T08:00")))
        assertEquals(at("2026-10-18T07:00"), Cron.parse("0 7 * * 0").next(at("2026-10-14T08:00")))
        assertEquals(at("2026-10-18T07:00"), Cron.parse("0 7 * * 7").next(at("2026-10-14T08:00")))
        assertFailsWith<IllegalArgumentException> { Cron.parse("0 25 * * *") }
        assertFailsWith<IllegalArgumentException> { Cron.parse("0 8 * *") }
    }

    @Test fun filters() {
        val data = buildJsonObject { put("package", "com.chat"); put("title", "Mum"); put("text", "Call me") }
        assertTrue(EventFilter.parse(listOf("package=com.chat", "text~CALL")).matches("notification.posted", data))
        assertFalse(EventFilter.parse(listOf("title!=Mum")).matches("notification.posted", data))
        assertTrue(EventFilter.parse(listOf("type=notification.posted")).matches("notification.posted", data))
        assertTrue(EventFilter.typeMatches("notification", "notification.posted"))
        assertTrue(EventFilter.typeMatches("notif*", "notification.posted"))
        assertFalse(EventFilter.typeMatches("notification.removed", "notification.posted"))
        assertFailsWith<IllegalArgumentException> { EventFilter.parse(listOf("nonsense")) }
    }
}

class WebhooksTest {
    @Test fun matchesTheReferenceExample() {
        assertEquals(
            "v1,g0hM9SsE+OTPJTGt/tmIKtSyZlE3uFJELVlNIOLJ1OE=",
            Webhooks.sign("whsec_MfKQ9r8GKYqrTwjUPD8ILPZIo2LaLaSw", "msg_p5jXN8AQM9LWM0D4loKWxJek", 1614265330, "{\"test\": 2432232314}"),
        )
    }
}
