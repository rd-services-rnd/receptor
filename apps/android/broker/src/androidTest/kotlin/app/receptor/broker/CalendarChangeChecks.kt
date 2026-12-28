package app.receptor.broker

import android.content.ContentUris
import android.content.ContentValues
import android.net.Uri
import android.provider.CalendarContract
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import app.receptor.broker.changes.AndroidCalendarReader
import app.receptor.broker.changes.AndroidEventStore
import receptor.core.changes.CalendarEvent
import receptor.core.changes.EventDraft
import receptor.core.changes.EventEdits
import receptor.core.changes.EventTarget
import receptor.core.changes.EventTiming
import receptor.core.changes.SeriesDates
import receptor.core.items.EventSpan

internal object CalendarChangeChecks {
    private const val ACCOUNT = "receptor-check"
    private const val HOUR_MS = 3_600_000L
    private const val DAY_MS = 24 * HOUR_MS
    private const val START_MS = 1_791_936_000_000L
    private const val ZONE = "Australia/Melbourne"

    fun verify(app: BrokerApp) {
        val calendarId = addCalendar(app)
        try {
            verifySingle(AndroidEventStore(app), calendarId)
            verifySeries(app, AndroidEventStore(app), calendarId)
        } finally {
            app.contentResolver.delete(ContentUris.withAppendedId(calendarsAsSyncAdapter(), calendarId), null, null)
        }
    }

    private fun verifySingle(store: AndroidEventStore, calendarId: Long) {
        val calendar = store.listCalendars().single { it.id == calendarId }
        check(calendar.canChange && calendar.account == ACCOUNT) { "Calendar $calendar" }
        val timing = EventTiming(START_MS, START_MS + HOUR_MS, false, ZONE)
        val target = EventTarget.Single(store.add(EventDraft(calendarId, "Lunch", timing, "Cafe", "Bring cake")))
        val added = getEvent(store, target)
        check(added.title == "Lunch" && added.timing == timing && added.location == "Cafe" && added.notes == "Bring cake") { "Added $added" }
        check(added.repeats == null && added.guestCount == 0) { "Added $added" }

        val allDay = EventTiming(START_MS / DAY_MS * DAY_MS, START_MS / DAY_MS * DAY_MS + 2 * DAY_MS, true, EventTiming.ALL_DAY_ZONE)
        store.edit(target, EventEdits("Trip", allDay, "", null))
        val edited = getEvent(store, target)
        check(edited.title == "Trip" && edited.timing == allDay && edited.location == "" && edited.notes == "Bring cake") { "Edited $edited" }
        store.delete(target)
        check(store.find(target) == null) { "The event is still there" }
    }

    private fun verifySeries(app: BrokerApp, store: AndroidEventStore, calendarId: Long) {
        val series = EventTarget.Series(addSyncedDailySeries(app, calendarId))
        val first = getEvent(store, series)
        check(first.repeats?.toText() == "Every day" && first.timing.endMs == START_MS + HOUR_MS) { "Series $first" }

        val second = EventTarget.Occurrence(series.id, START_MS + DAY_MS)
        val moved = EventTiming(START_MS + DAY_MS + HOUR_MS, START_MS + DAY_MS + 3 * HOUR_MS, false, ZONE)
        check(getEvent(store, second).timing.startMs == second.startMs) { "Second date ${getEvent(store, second)}" }
        val changedId = store.edit(second, EventEdits("Swim", moved, null, null))
        val changed = getEvent(store, EventTarget.Single(changedId))
        check(changed.title == "Swim" && changed.timing == moved && changed.repeats == null) { "Changed date $changed" }

        val third = EventTarget.Occurrence(series.id, START_MS + 2 * DAY_MS)
        store.delete(third)
        check(store.find(second) == null && store.find(third) == null) { "Changed dates are still in the series" }
        check(getEvent(store, series).dates == SeriesDates(1, 1)) { "Series dates ${getEvent(store, series).dates}" }
        verifyListed(app, store, series.id, changedId)
        store.delete(EventTarget.Single(changedId))
        check(getEvent(store, series).dates == SeriesDates(0, 2)) { "Series dates ${getEvent(store, series).dates}" }

        val later = EventTiming(START_MS + HOUR_MS, START_MS + 3 * HOUR_MS, false, ZONE)
        store.edit(series, EventEdits(null, later, null, "Weights"))
        val edited = getEvent(store, series)
        check(edited.timing == later && edited.notes == "Weights" && edited.repeats == first.repeats) { "Edited series $edited" }
        store.delete(series)
        check(store.find(series) == null) { "The series is still there" }
    }

    private fun verifyListed(app: BrokerApp, store: AndroidEventStore, seriesId: Long, changedId: Long) {
        val reader = AndroidCalendarReader(app, store)
        val calendars = reader.listReadable().filter { it.account == ACCOUNT }
        val listed = reader.listEvents(EventSpan(START_MS, START_MS + 3 * DAY_MS + HOUR_MS), calendars, 10)
        val expected = listOf(
            Triple(seriesId, START_MS, true), Triple(changedId, START_MS + DAY_MS + HOUR_MS, false), Triple(seriesId, START_MS + 3 * DAY_MS, true),
        )
        check(listed.map { Triple(it.id, it.timing.startMs, it.repeats) } == expected) { "Listed $listed" }
        check(listed.first().run { title == "Gym" && timing.endMs == START_MS + HOUR_MS && calendar.title == "Check" && guestCount == 0 }) { "Listed $listed" }
    }

    private fun getEvent(store: AndroidEventStore, target: EventTarget): CalendarEvent = checkNotNull(store.find(target)) { "No event for $target" }

    private fun addCalendar(app: BrokerApp): Long {
        val values = ContentValues().apply {
            put(Calendars.ACCOUNT_NAME, ACCOUNT)
            put(Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
            put(Calendars.NAME, ACCOUNT)
            put(Calendars.CALENDAR_DISPLAY_NAME, "Check")
            put(Calendars.CALENDAR_COLOR, 0)
            put(Calendars.CALENDAR_ACCESS_LEVEL, Calendars.CAL_ACCESS_OWNER)
            put(Calendars.OWNER_ACCOUNT, ACCOUNT)
            put(Calendars.SYNC_EVENTS, 1)
        }
        return ContentUris.parseId(checkNotNull(app.contentResolver.insert(calendarsAsSyncAdapter(), values)))
    }

    private fun addSyncedDailySeries(app: BrokerApp, calendarId: Long): Long {
        val values = ContentValues().apply {
            put(Events.CALENDAR_ID, calendarId)
            put(Events.TITLE, "Gym")
            put(Events.DTSTART, START_MS)
            put(Events.DURATION, "PT1H")
            put(Events.EVENT_TIMEZONE, ZONE)
            put(Events.RRULE, "FREQ=DAILY;COUNT=10")
            put(Events._SYNC_ID, "gym-series")
        }
        return ContentUris.parseId(checkNotNull(app.contentResolver.insert(toSyncAdapter(Events.CONTENT_URI), values)))
    }

    private fun calendarsAsSyncAdapter() = toSyncAdapter(Calendars.CONTENT_URI)

    private fun toSyncAdapter(uri: Uri): Uri = uri.buildUpon()
        .appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true")
        .appendQueryParameter(Calendars.ACCOUNT_NAME, ACCOUNT)
        .appendQueryParameter(Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
        .build()
}
