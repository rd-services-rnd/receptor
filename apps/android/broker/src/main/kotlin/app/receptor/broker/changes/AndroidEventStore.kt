package app.receptor.broker.changes

import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.provider.CalendarContract.Attendees
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Instances
import app.receptor.broker.BrokerApp
import receptor.core.changes.CalendarEvent
import receptor.core.changes.CalendarInfo
import receptor.core.changes.EventDraft
import receptor.core.changes.EventDuration
import receptor.core.changes.EventEdits
import receptor.core.changes.EventStore
import receptor.core.changes.EventTarget
import receptor.core.changes.EventTiming
import receptor.core.changes.RepeatRule
import receptor.core.changes.SeriesDates
import receptor.core.cli.Reason
import receptor.core.cli.Reasons

internal class AndroidEventStore(private val app: BrokerApp) : EventStore {
    private val resolver: ContentResolver get() = app.contentResolver

    override fun listCalendars(): List<CalendarInfo> {
        ItemStoreAccess.CALENDAR.requireChangeable(app)
        return readCalendars()
    }

    fun readCalendars(): List<CalendarInfo> = resolver.listRows(Calendars.CONTENT_URI, CALENDAR_COLUMNS, null, emptyList()) { row ->
        CalendarInfo(
            id = checkNotNull(row.findLong(Calendars._ID)),
            title = row.getText(Calendars.CALENDAR_DISPLAY_NAME),
            account = row.getText(Calendars.ACCOUNT_NAME),
            isPrimary = row.getFlag(Calendars.IS_PRIMARY),
            canChange = (row.findLong(Calendars.CALENDAR_ACCESS_LEVEL) ?: 0) >= Calendars.CAL_ACCESS_CONTRIBUTOR,
        )
    }

    override fun find(target: EventTarget): CalendarEvent? {
        val calendars = listCalendars()
        val event = resolver.listRows(getUri(target.id), EVENT_COLUMNS, "${Events.DELETED}=0", emptyList()) { readEvent(it, calendars) }.singleOrNull()
        if (event == null || target !is EventTarget.Occurrence) return event
        val (startMs, endMs) = findInstance(target) ?: return null
        return event.copy(timing = event.timing.copy(startMs = startMs, endMs = endMs))
    }

    override fun add(draft: EventDraft): Long = writeOrRefuse("Adding an event failed") {
        val values = ContentValues().apply {
            put(Events.CALENDAR_ID, draft.calendarId)
            put(Events.TITLE, draft.title)
            put(Events.EVENT_LOCATION, draft.location)
            put(Events.DESCRIPTION, draft.notes)
            putTiming(draft.timing)
            put(Events.DTEND, draft.timing.endMs)
        }
        ContentUris.parseId(checkNotNull(resolver.insert(Events.CONTENT_URI, values)))
    }

    override fun edit(target: EventTarget, edits: EventEdits): Long = writeOrRefuse("Editing an event failed") {
        val values = ContentValues().apply {
            edits.title?.let { put(Events.TITLE, it) }
            edits.location?.let { put(Events.EVENT_LOCATION, it) }
            edits.notes?.let { put(Events.DESCRIPTION, it) }
            edits.timing?.let { timing ->
                putTiming(timing)
                if (target is EventTarget.Single) {
                    put(Events.DTEND, timing.endMs)
                    putNull(Events.DURATION)
                } else {
                    put(Events.DURATION, EventDuration.build(timing))
                }
            }
        }
        if (target is EventTarget.Occurrence) return@writeOrRefuse insertException(target, values)
        requireOne(resolver.update(getUri(target.id), values, null, null))
        target.id
    }

    override fun delete(target: EventTarget) = writeOrRefuse("Deleting an event failed") {
        when {
            target is EventTarget.Occurrence -> insertException(target, buildCancelled())
            isChangedDateOfSeries(target.id) -> requireOne(resolver.update(getUri(target.id), buildCancelled(), null, null))
            else -> requireOne(resolver.delete(getUri(target.id), null, null))
        }
        Unit
    }

    private fun ContentValues.putTiming(timing: EventTiming) {
        put(Events.DTSTART, timing.startMs)
        put(Events.EVENT_TIMEZONE, timing.zoneId)
        put(Events.ALL_DAY, if (timing.isAllDay) 1 else 0)
    }

    private fun buildCancelled() = ContentValues().apply { put(Events.STATUS, Events.STATUS_CANCELED) }

    private fun insertException(target: EventTarget.Occurrence, values: ContentValues): Long {
        values.put(Events.ORIGINAL_INSTANCE_TIME, target.startMs)
        return ContentUris.parseId(checkNotNull(resolver.insert(ContentUris.withAppendedId(Events.CONTENT_EXCEPTION_URI, target.id), values)))
    }

    private fun requireOne(count: Int) {
        if (count != 1) throw Reasons.fail(Reason.FAILED, "Android didn't save the change.")
    }

    private fun getUri(id: Long): Uri = ContentUris.withAppendedId(Events.CONTENT_URI, id)

    private fun isChangedDateOfSeries(id: Long): Boolean =
        resolver.listRows(getUri(id), listOf(Events.ORIGINAL_ID), null, emptyList()) { it.findLong(Events.ORIGINAL_ID) }.singleOrNull() != null

    private fun findInstance(target: EventTarget.Occurrence): Pair<Long, Long>? {
        val uri = Instances.CONTENT_URI.buildUpon().let {
            ContentUris.appendId(it, target.startMs - INSTANCE_SEARCH_MS)
            ContentUris.appendId(it, target.startMs + INSTANCE_SEARCH_MS)
            it.build()
        }
        return resolver.listRows(uri, listOf(Instances.BEGIN, Instances.END), "${Instances.EVENT_ID}=? AND ${Instances.BEGIN}=?", listOf(target.id, target.startMs)) {
            checkNotNull(it.findLong(Instances.BEGIN)) to checkNotNull(it.findLong(Instances.END))
        }.firstOrNull()
    }

    private fun readEvent(row: Cursor, calendars: List<CalendarInfo>): CalendarEvent? {
        val id = checkNotNull(row.findLong(Events._ID))
        val calendar = calendars.firstOrNull { it.id == row.findLong(Events.CALENDAR_ID) } ?: return null
        val startMs = row.findLong(Events.DTSTART) ?: return null
        val isAllDay = row.getFlag(Events.ALL_DAY)
        val rule = row.getText(Events.RRULE)
        val extraDates = row.getText(Events.RDATE)
        return CalendarEvent(
            id = id,
            calendar = calendar,
            title = row.getText(Events.TITLE),
            timing = EventTiming(
                startMs, row.findLong(Events.DTEND) ?: (startMs + (EventDuration.findMs(row.findText(Events.DURATION)) ?: 0)), isAllDay,
                if (isAllDay) EventTiming.ALL_DAY_ZONE else row.getText(Events.EVENT_TIMEZONE),
            ),
            location = row.getText(Events.EVENT_LOCATION),
            notes = row.getText(Events.DESCRIPTION),
            repeats = if (rule.isEmpty() && extraDates.isEmpty()) null else RepeatRule(rule, extraDates.isNotEmpty() || row.getText(Events.EXRULE).isNotEmpty()),
            dates = countSeriesDates(id, row.getText(Events.EXDATE)),
            guestCount = countGuests(id, row.getText(Events.OWNER_ACCOUNT)),
        )
    }

    private fun countSeriesDates(id: Long, removedDates: String): SeriesDates {
        val statuses = resolver.listRows(Events.CONTENT_URI, listOf(Events.STATUS), "${Events.ORIGINAL_ID}=? AND ${Events.DELETED}=0", listOf(id)) { it.findLong(Events.STATUS) }
        val deletedCount = statuses.count { it == Events.STATUS_CANCELED.toLong() }
        return SeriesDates(statuses.size - deletedCount, deletedCount + removedDates.split(',').count { it.isNotBlank() })
    }

    fun countGuests(id: Long, owner: String): Int =
        resolver.listRows(Attendees.CONTENT_URI, listOf(Attendees.ATTENDEE_EMAIL), "${Attendees.EVENT_ID}=?", listOf(id)) { it.getText(Attendees.ATTENDEE_EMAIL) }
            .count { !it.equals(owner, ignoreCase = true) }

    private companion object {
        const val INSTANCE_SEARCH_MS = 86_400_000L
        val CALENDAR_COLUMNS = listOf(Calendars._ID, Calendars.CALENDAR_DISPLAY_NAME, Calendars.ACCOUNT_NAME, Calendars.IS_PRIMARY, Calendars.CALENDAR_ACCESS_LEVEL)
        val EVENT_COLUMNS = listOf(
            Events._ID, Events.CALENDAR_ID, Events.TITLE, Events.DTSTART, Events.DTEND, Events.DURATION, Events.ALL_DAY, Events.EVENT_TIMEZONE,
            Events.EVENT_LOCATION, Events.DESCRIPTION, Events.RRULE, Events.RDATE, Events.EXRULE, Events.EXDATE, Events.OWNER_ACCOUNT,
        )
    }
}
