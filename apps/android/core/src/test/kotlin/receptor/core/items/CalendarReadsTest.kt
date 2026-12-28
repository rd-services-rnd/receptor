package receptor.core.items

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.Exit
import receptor.core.cli.Reason
import receptor.core.changes.CalendarInfo
import receptor.core.changes.EventTarget
import receptor.core.changes.EventTiming
import receptor.core.cli.Args
import java.time.Instant
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

class CalendarReadsTest {
    private val zone = ZoneId.of("Australia/Melbourne")
    private val nowMs = toMs("2026-10-14T00:00:00Z")
    private val home = CalendarInfo(1, "Home", "sam@example.com", isPrimary = true, canChange = true)
    private val holidays = CalendarInfo(2, "Holidays", "", isPrimary = false, canChange = false)
    private val gym = ListedEvent(
        6, home, "Gym", EventTiming(toMs("2026-10-14T07:00:00Z"), toMs("2026-10-14T08:00:00Z"), false, "Australia/Melbourne"), true, 2, "Pool", "Bring a towel",
    )

    private inner class Diary : CalendarReader {
        val asked = mutableListOf<Pair<EventSpan, List<Long>>>()
        var events = listOf(gym)
        override fun listReadable() = listOf(home, holidays)
        override fun listEvents(span: EventSpan, calendars: List<CalendarInfo>, limit: Int) = events.also { asked += span to calendars.map { it.id } }.take(limit)
    }

    private val diary = Diary()
    private var markCount = 0
    private val phone = ReadHarness(nowMs, listOf(CalendarList(diary) { markCount++ }, CalendarEvents(diary, { zone }) { markCount++ }))

    private fun toMs(text: String) = Instant.parse(text).toEpochMilli()

    private fun getText(key: String) = phone.rows.single().getValue(key).jsonPrimitive.content

    @Test fun `calendars have the pinned fields`() = runTest {
        assertEquals(Exit.OK, phone.run("calendar", "list"))
        assertEquals(ReadHarness.listPinnedFields("calendar list"), phone.rows.first().keys.toList())
        assertEquals("""{"id":2,"title":"Holidays","writable":false}""", phone.rows.last().toString())
        assertEquals(1, markCount)
    }

    @Test fun `events have the pinned fields and count as other people's words`() = runTest {
        assertEquals(Exit.OK, phone.run("calendar", "events"))
        assertEquals(ReadHarness.listPinnedFields("calendar events"), phone.rows.single().keys.toList())
        assertEquals(listOf("2026-10-14T18:00:00+11:00", "2026-10-14T19:00:00+11:00", "2026-10-14T18:00:00+11:00"), listOf("start", "end", "occurrence").map(::getText))
        assertEquals(1, markCount)
    }

    @Test fun `a one-time code in an event is hidden`() = runTest {
        diary.events = listOf(gym.copy(title = "Your login code is 482913", location = "Gate code 7731", notes = "Verification code: 551204"))
        assertEquals(Exit.OK, phone.run("calendar", "events"))
        assertEquals(
            listOf("Your login code is [code hidden]", "Gate code [code hidden]", "Verification code: [code hidden]"), listOf("title", "location", "notes").map(::getText),
        )
    }

    @Test fun `the span runs forward from now for a week unless told otherwise`() = runTest {
        phone.run("calendar", "events")
        phone.run("calendar", "events", "--from", "2d", "--to", "2026-10-20", "--calendar", "2")
        assertEquals(
            listOf(
                EventSpan(nowMs, nowMs + 7 * 86_400_000L) to listOf(1L, 2L),
                EventSpan(nowMs + 2 * 86_400_000L, toMs("2026-10-19T13:00:00Z")) to listOf(2L),
            ),
            diary.asked,
        )
    }

    @Test fun `a span that ends first and an unknown calendar are refused`() = runTest {
        assertEquals(Exit.USAGE, phone.run("calendar", "events", "--from", "3d", "--to", "1d"))
        assertEquals(Reason.NOT_FOUND.exit, phone.run("calendar", "events", "--calendar", "9"))
        assertContains(phone.error, "receptor calendar list")
        assertEquals(emptyList(), diary.asked)
    }

    @Test fun `a time too far ahead to count is refused`() = runTest {
        val longestDays = "${Long.MAX_VALUE / 86_400_000L}d"
        val almostTooFar = "${(Long.MAX_VALUE - nowMs) / 86_400_000L}d"
        for ((option, words) in listOf("--from" to listOf("--from", longestDays), "--to" to listOf("--to", longestDays), "--from" to listOf("--from", almostTooFar))) {
            assertEquals(Exit.USAGE, phone.run("calendar", "events", *words.toTypedArray()))
            assertContains(phone.error, "$option is too far ahead")
        }
        assertEquals(emptyList(), diary.asked)
    }

    @Test fun `an all-day event keeps its own days wherever the phone is`() = runTest {
        diary.events = listOf(gym.copy(timing = EventTiming(toMs("2026-10-14T00:00:00Z"), toMs("2026-10-16T00:00:00Z"), true, "UTC")))
        phone.run("calendar", "events")
        assertEquals(listOf("2026-10-14T00:00:00+11:00", "2026-10-15T23:59:59+11:00"), listOf("start", "end").map(::getText))
        assertEquals(null, phone.rows.single()["tz"])
    }

    @Test fun `the occurrence shown names exactly that date when it is given back`() = runTest {
        val timings = listOf(gym.timing, EventTiming(toMs("2026-10-14T00:00:00Z"), toMs("2026-10-15T00:00:00Z"), true, "UTC"), gym.timing.copy(startMs = toMs("2026-04-04T16:30:00Z")))
        for (timing in timings) {
            diary.events = listOf(gym.copy(timing = timing))
            phone.run("calendar", "events")
            val args = Args.parse(listOf("--occurrence", getText("occurrence")), EventTarget.OPTIONS)
            assertEquals(EventTarget.Occurrence(6, timing.startMs), EventTarget.parse(6, args, zone))
        }
    }
}
