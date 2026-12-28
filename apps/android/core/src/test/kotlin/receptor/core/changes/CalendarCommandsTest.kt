package receptor.core.changes

import kotlinx.coroutines.test.runTest
import receptor.core.Exit
import receptor.core.policy.Answer
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

class CalendarCommandsTest {
    private val zone = ZoneId.of("Australia/Melbourne")
    private val home = CalendarInfo(1, "Home", "sam@example.com", isPrimary = true, canChange = true)
    private val holidays = CalendarInfo(2, "Holidays", "", isPrimary = false, canChange = false)
    private val lunch = CalendarEvent(5, home, "Lunch", timed("2026-10-14T12:00+11:00", "2026-10-14T13:00+11:00"), "Cafe", "", null, SeriesDates(), 2)
    private val gym = lunch.copy(id = 6, title = "Gym", repeats = RepeatRule("FREQ=WEEKLY;INTERVAL=2", false), guestCount = 0)

    private fun toMs(text: String) = OffsetDateTime.parse(text).toInstant().toEpochMilli()

    private fun timed(start: String, end: String) = EventTiming(toMs(start), toMs(end), false, "Australia/Melbourne")

    private inner class Book : EventStore {
        val events = mutableMapOf(5L to lunch, 6L to gym)
        val writes = mutableListOf<Any>()
        var calendars = listOf(home, holidays)
        override fun listCalendars() = calendars
        override fun find(target: EventTarget): CalendarEvent? {
            val event = events[target.id]
            return if (target is EventTarget.Occurrence && target.startMs != event?.timing?.startMs) null else event
        }
        override fun add(draft: EventDraft): Long = 9L.also { writes += draft }
        override fun edit(target: EventTarget, edits: EventEdits): Long = target.id.also { writes += target to edits }
        override fun delete(target: EventTarget) { writes += target }
    }

    private val book = Book()
    private val phone = ChangeHarness { audit ->
        val time = { ItemTimeText(zone, Locale.UK, true) }
        listOf(CalendarAdd(audit, book, time), CalendarEdit(audit, book, time), CalendarDelete(audit, book, time))
    }

    @Test fun `adding uses the main calendar and the phone's time zone`() = runTest {
        assertEquals(Exit.OK, phone.run("calendar", "add", "--title", "Dentist", "--start", "2026-10-15T09:30", "--end", "2026-10-15T10:00", "--notes", "Bring card"))
        assertEquals(
            mapOf(
                "Event" to "Dentist", "Starts" to "Thu 15 Oct 2026, 09:30", "Ends" to "Thu 15 Oct 2026, 10:00",
                "Calendar" to "Home\nsam@example.com", "Notes" to "Bring card",
            ),
            phone.fields,
        )
        assertEquals(listOf<Any>(EventDraft(1, "Dentist", timed("2026-10-15T09:30+11:00", "2026-10-15T10:00+11:00"), "", "Bring card")), book.writes)
        assertEquals("""{"id":9,"title":"Dentist"}""", phone.output)
    }

    @Test fun `all day events end on the last day named`() = runTest {
        phone.run("calendar", "add", "--title", "Trip", "--start", "2026-10-15", "--end", "2026-10-16", "--all-day")
        assertEquals("Fri 16 Oct 2026", phone.fields["Ends"])
        assertEquals(EventTiming(toMs("2026-10-15T00:00Z"), toMs("2026-10-17T00:00Z"), true, "UTC"), (book.writes.single() as EventDraft).timing)
    }

    @Test fun `editing shows now and new and who may be told`() = runTest {
        assertEquals(Exit.OK, phone.run("calendar", "edit", "5", "--location", "", "--start", "2026-10-14T13:00", "--end", "2026-10-14T14:00"))
        assertEquals("Now: Cafe\nNew: None", phone.fields["Location"])
        assertEquals("Now: Wed 14 Oct 2026, 12:00\nNew: Wed 14 Oct 2026, 13:00", phone.fields["Starts"])
        assertEquals("2 guests, who may be told", phone.fields["Guests"])
        val edits = EventEdits(null, timed("2026-10-14T13:00+11:00", "2026-10-14T14:00+11:00"), "", null)
        assertEquals(listOf<Any>(EventTarget.Single(5) to edits), book.writes)
    }

    @Test fun `a repeating event is never changed without saying which`() = runTest {
        for (words in listOf(arrayOf("calendar", "delete", "6"), arrayOf("calendar", "edit", "6", "--title", "Swim"))) {
            assertEquals(Exit.FAILED, phone.run(*words))
            assertContains(phone.error, "--occurrence TIME for one event or --series")
        }
        assertEquals(0, phone.requests.size)
        assertEquals(Exit.OK, phone.run("calendar", "delete", "6", "--occurrence", java.time.Instant.ofEpochMilli(gym.timing.startMs).toString()))
        assertEquals("Only this event", phone.fields["Applies to"])
        assertEquals(Exit.OK, phone.run("calendar", "delete", "6", "--series"))
        assertEquals("Every event in the series", phone.fields["Applies to"])
        assertEquals("Every 2 weeks", phone.fields["Repeats"])
        assertEquals(listOf<Any>(EventTarget.Occurrence(6, gym.timing.startMs), EventTarget.Series(6)), book.writes)
    }

    @Test fun `a series moves its clock time and keeps its days`() = runTest {
        assertEquals(Exit.OK, phone.run("calendar", "edit", "6", "--series", "--start", "18:00", "--end", "19:30"))
        assertEquals("Now: 12:00\nNew: 18:00", phone.fields["Starts"])
        val edits = EventEdits(null, timed("2026-10-14T18:00+11:00", "2026-10-14T19:30+11:00"), null, null)
        assertEquals(listOf<Any>(EventTarget.Series(6) to edits), book.writes)
    }

    @Test fun `a series clock time that happens twice points to changing one event`() = runTest {
        book.events[6] = gym.copy(timing = timed("2027-04-04T12:00+10:00", "2027-04-04T13:00+10:00"))
        assertEquals(Exit.USAGE, phone.run("calendar", "edit", "6", "--series", "--start", "02:30", "--end", "04:00"))
        assertContains(phone.error, "--start happens twice when the clocks change in Australia/Melbourne. Use --occurrence to change one event instead")
        assertEquals(Exit.USAGE, phone.run("calendar", "add", "--title", "Night", "--start", "2027-04-04T02:30", "--end", "2027-04-04T04:00"))
        assertContains(phone.error, "Add an offset such as +11:00")
    }

    @Test fun `moving an event to the second of two equal clock times shows which is which`() = runTest {
        book.events[5] = lunch.copy(timing = timed("2027-04-04T02:30+11:00", "2027-04-04T04:00+10:00"))
        assertEquals(Exit.OK, phone.run("calendar", "edit", "5", "--start", "2027-04-04T02:30+10:00", "--end", "2027-04-04T04:00"), phone.error)
        assertEquals("Now: Sun 4 Apr 2027, 02:30 (UTC+11:00)\nNew: Sun 4 Apr 2027, 02:30 (UTC+10:00)", phone.fields["Starts"])
        assertEquals(null, phone.fields["Ends"])
        assertEquals(listOf<Any>(EventTarget.Single(5) to EventEdits(null, timed("2027-04-04T02:30+10:00", "2027-04-04T04:00+10:00"), null, null)), book.writes)
    }

    @Test fun `a series up to a day long ends at the next time named`() = runTest {
        val late = timed("2026-10-14T22:00+11:00", "2026-10-15T00:00+11:00")
        val evening = timed("2026-10-14T21:00+11:00", "2026-10-14T22:00+11:00")
        val fullDay = timed("2026-10-14T09:00+11:00", "2026-10-15T09:00+11:00")
        val weekend = timed("2026-10-16T18:00+11:00", "2026-10-18T10:00+11:00")
        val moves = listOf(
            Triple(late, "20:00" to "22:00", timed("2026-10-14T20:00+11:00", "2026-10-14T22:00+11:00")),
            Triple(evening, "23:00" to "01:00", timed("2026-10-14T23:00+11:00", "2026-10-15T01:00+11:00")),
            Triple(fullDay, "10:00" to "10:00", timed("2026-10-14T10:00+11:00", "2026-10-15T10:00+11:00")),
            Triple(weekend, "17:00" to "09:00", timed("2026-10-16T17:00+11:00", "2026-10-18T09:00+11:00")),
        )
        for ((before, clock, after) in moves) {
            book.writes.clear()
            book.events[6] = gym.copy(timing = before)
            assertEquals(Exit.OK, phone.run("calendar", "edit", "6", "--series", "--start", clock.first, "--end", clock.second), phone.error)
            assertEquals(listOf<Any>(EventTarget.Series(6) to EventEdits(null, after, null, null)), book.writes)
        }
    }

    @Test fun `a series with dates of its own keeps its time`() = runTest {
        val untilNoon = RepeatRule("FREQ=DAILY;UNTIL=20261101T010000Z", false)
        val fixed = listOf(
            gym.copy(dates = SeriesDates(changedCount = 1)), gym.copy(dates = SeriesDates(deletedCount = 1)),
            gym.copy(repeats = RepeatRule("FREQ=DAILY", true)), gym.copy(repeats = untilNoon),
        )
        for (event in fixed) {
            book.events[6] = event
            assertEquals(Exit.FAILED, phone.run("calendar", "edit", "6", "--series", "--start", "18:00", "--end", "19:00"))
        }
        assertEquals(0, phone.requests.size)
        book.events[6] = gym.copy(repeats = RepeatRule("FREQ=DAILY;UNTIL=20261101T125959Z", false))
        assertEquals(Exit.OK, phone.run("calendar", "edit", "6", "--series", "--start", "18:00", "--end", "19:00"))
    }

    @Test fun `an event that changes while the owner decides is left alone`() = runTest {
        phone.onAsk = { book.events[5] = lunch.copy(guestCount = 3); Answer.APPROVED }
        assertEquals(Exit.FAILED, phone.run("calendar", "delete", "5"))
        assertEquals(emptyList(), book.writes)
    }

    @Test fun `requests that can't work never reach the owner`() = runTest {
        book.events[7] = lunch.copy(id = 7, calendar = holidays)
        val refused = listOf(
            "calendar delete 7", "calendar delete 5 --series", "calendar delete 4", "calendar delete 6 --series --occurrence 2026-10-14T18:00",
            "calendar delete 6 --occurrence 2026-10-14T18:01", "calendar edit 5", "calendar edit 5 --title Lunch", "calendar edit 5 --start 2026-10-14T13:00",
            "calendar edit 6 --series --start 18:00 --end 18:00",
            "calendar add --title X --start 2026-10-14T13:00 --end 2026-10-14T12:00", "calendar add --title X --start 2026-02-30 --all-day",
            "calendar add --title X --start 2026-10-14T13:00 --end 2026-10-14T14:00 --calendar 2", "calendar add --title X --start 2026-10-04T02:30 --end 2026-10-04T04:00",
            "calendar add --title X --start 2026-10-14T13:00 --end 2026-10-14T14:00 --tz Mars",
        )
        for (line in refused) {
            val code = phone.run(*line.split(' ').toTypedArray())
            assertContains(REFUSED, code, "$line gave $code ${phone.error}")
        }
        book.calendars = listOf(home.copy(isPrimary = false), home.copy(id = 3, isPrimary = false))
        assertEquals(Exit.FAILED, phone.run("calendar", "add", "--title", "X", "--start", "2026-10-14", "--all-day"))
        assertContains(phone.error, "more than one calendar")
        assertEquals(0, phone.requests.size)
        assertEquals(emptyList(), book.writes)
    }

    @Test fun `other time zones are named`() = runTest {
        phone.run("calendar", "add", "--title", "Call", "--start", "2026-10-15T09:00", "--end", "2026-10-15T10:00", "--tz", "America/New_York")
        assertEquals("Thu 15 Oct 2026, 09:00 (New York time)", phone.fields["Starts"])
    }

    private companion object {
        val REFUSED = setOf(Exit.USAGE, Exit.FAILED, Exit.UNAVAILABLE)
    }
}
