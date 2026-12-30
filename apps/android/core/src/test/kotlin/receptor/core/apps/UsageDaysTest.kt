package receptor.core.apps

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UsageDaysTest {
    private val zone = ZoneId.of("Australia/Melbourne")
    private val monday = LocalDate.of(2026, 11, 2)
    private val events = mutableListOf<UsageEvent>()

    private fun toMs(day: LocalDate, time: String) = LocalDateTime.parse("${day}T$time").atZone(zone).toInstant().toEpochMilli()

    private fun add(time: String, kind: UsageEventKind, app: String? = null, day: LocalDate = monday) {
        events += UsageEvent(toMs(day, time), kind, app)
    }

    private fun use(app: String, from: String, until: String, day: LocalDate = monday) {
        add(from, UsageEventKind.UNLOCKED, day = day)
        add(from, UsageEventKind.APP_OPENED, app, day)
        add(until, UsageEventKind.APP_LEFT, app, day)
        add(until, UsageEventKind.SCREEN_OFF, day = day)
        add(until, UsageEventKind.LOCKED, day = day)
    }

    private fun build(now: String = "12:00", today: LocalDate = monday.plusDays(1), first: LocalDate = monday, zone: ZoneId = this.zone) =
        UsageDays(zone) {
            when (it) {
                "home" -> UsageAppKind.HOME_SCREEN
                "hidden" -> UsageAppKind.HIDDEN
                else -> UsageAppKind.APP
            }
        }.build(events, first, toMs(today, now))

    private fun toMinutes(ms: Long) = ms / UsageDays.MINUTE_MS

    @Test fun `a day counts time in apps, unlocks, quick checks, busiest hours and first apps`() {
        add("00:00", UsageEventKind.SCREEN_OFF)
        use("chat", "08:00", "08:10")
        use("chat", "09:00", "09:00:40")
        use("news", "09:50", "10:20")

        val day = build().first()

        assertEquals(monday, day.date)
        assertTrue(day.isComplete)
        assertEquals(40, toMinutes(day.appMs))
        assertEquals(3, day.unlocks)
        assertEquals(1, day.quickChecks)
        assertEquals(listOf(10 to 20L, 9 to 10L, 8 to 10L), day.busiestHours.map { it.hour to toMinutes(it.appMs) })
        assertEquals(listOf(UsageDay.OpenedFirst("chat", 2), UsageDay.OpenedFirst("news", 1)), day.openedFirst)
    }

    @Test fun `the home screen is passed over, and a hidden app is never counted or replaced by the next app`() {
        add("08:00", UsageEventKind.UNLOCKED)
        add("08:00:01", UsageEventKind.APP_OPENED, "home")
        add("08:05", UsageEventKind.APP_OPENED, "chat")
        add("08:10", UsageEventKind.LOCKED)
        add("09:00", UsageEventKind.UNLOCKED)
        add("09:00:01", UsageEventKind.APP_OPENED, "hidden")
        add("09:30", UsageEventKind.APP_OPENED, "news")
        add("09:32", UsageEventKind.LOCKED)

        val day = build().first()

        assertEquals(7, toMinutes(day.appMs))
        assertEquals(2, day.unlocks)
        assertEquals(listOf(UsageDay.OpenedFirst("chat", 1)), day.openedFirst)
    }

    @Test fun `an app already in front when the lock clears is the first app`() {
        add("08:00", UsageEventKind.SCREEN_ON)
        add("08:00:01", UsageEventKind.APP_OPENED, "chat")
        add("08:00:02", UsageEventKind.UNLOCKED)
        add("08:03", UsageEventKind.LOCKED)

        assertEquals(listOf(UsageDay.OpenedFirst("chat", 1)), build().first().openedFirst)
    }

    @Test fun `time over midnight is split between the days`() {
        use("films", "23:50", "23:55")
        add("23:58", UsageEventKind.APP_OPENED, "films")
        add("00:20", UsageEventKind.APP_LEFT, "films", monday.plusDays(1))

        val days = build()

        assertEquals(listOf(7L, 20L), days.map { toMinutes(it.appMs) })
        assertEquals(listOf(1, 0), days.map { it.unlocks })
    }

    @Test fun `days before the record starts are left out, and a day it starts in isn't complete`() {
        use("chat", "15:00", "15:10")
        use("chat", "15:00", "15:10", monday.plusDays(1))

        val days = build(today = monday.plusDays(2), first = monday.minusDays(5))

        assertEquals(listOf(monday to false, monday.plusDays(1) to true, monday.plusDays(2) to false), days.map { it.date to it.isComplete })
        assertEquals(0, days.last().appMs)
        assertEquals(emptyList(), UsageDays(zone) { UsageAppKind.APP }.build(emptyList(), monday, toMs(monday, "12:00")))
    }

    @Test fun `a phone with no lock says nothing about unlocks`() {
        add("08:00", UsageEventKind.SCREEN_ON)
        add("08:00", UsageEventKind.APP_OPENED, "chat")
        add("08:10", UsageEventKind.SCREEN_OFF)

        val day = build().first()

        assertEquals(10, toMinutes(day.appMs))
        assertEquals(null, day.unlocks)
        assertEquals(null, day.quickChecks)
    }

    @Test fun `time while the phone was off after an abrupt stop isn't counted`() {
        add("08:00", UsageEventKind.APP_OPENED, "chat")
        add("08:05", UsageEventKind.SCREEN_ON)
        add("11:00", UsageEventKind.STARTED_UP)

        assertEquals(5, toMinutes(build().first().appMs))
    }

    @Test fun `the hours of a day the clocks change add up to its real length`() {
        val changeDay = LocalDate.of(2026, 10, 4)
        add("00:00", UsageEventKind.APP_OPENED, "films", changeDay)
        add("04:00", UsageEventKind.APP_LEFT, "films", changeDay)

        val day = build(today = changeDay.plusDays(1), first = changeDay).first()

        assertEquals(180, toMinutes(day.appMs))
        assertFalse(day.busiestHours.any { it.hour == 2 })
    }
}
