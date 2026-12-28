package app.receptor.broker.changes

import android.content.ContentUris
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Instances
import app.receptor.broker.BrokerApp
import receptor.core.changes.CalendarInfo
import receptor.core.changes.EventTiming
import receptor.core.items.CalendarReader
import receptor.core.items.EventSpan
import receptor.core.items.ListedEvent

internal class AndroidCalendarReader(private val app: BrokerApp, private val store: AndroidEventStore) : CalendarReader {
    override fun listReadable(): List<CalendarInfo> {
        ItemStoreAccess.CALENDAR.requireReadable(app)
        return store.readCalendars()
    }

    override fun listEvents(span: EventSpan, calendars: List<CalendarInfo>, limit: Int): List<ListedEvent> {
        ItemStoreAccess.CALENDAR.requireReadable(app)
        val byId = calendars.associateBy { it.id }
        val uri = Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, span.fromMs)
            ContentUris.appendId(it, span.toMs)
        }.build()
        return app.contentResolver.listRows(uri, COLUMNS, null, emptyList()) { row ->
            val calendar = byId[row.findLong(Instances.CALENDAR_ID)]
            if (calendar == null || row.findLong(Instances.STATUS) == Events.STATUS_CANCELED.toLong()) return@listRows null
            val isAllDay = row.getFlag(Instances.ALL_DAY)
            ListedEvent(
                id = checkNotNull(row.findLong(Instances.EVENT_ID)),
                calendar = calendar,
                title = row.getText(Instances.TITLE),
                timing = EventTiming(
                    checkNotNull(row.findLong(Instances.BEGIN)), checkNotNull(row.findLong(Instances.END)), isAllDay,
                    if (isAllDay) EventTiming.ALL_DAY_ZONE else row.getText(Instances.EVENT_TIMEZONE),
                ),
                repeats = row.getText(Instances.RRULE).isNotEmpty() || row.getText(Instances.RDATE).isNotEmpty(),
                guestCount = 0,
                location = row.getText(Instances.EVENT_LOCATION),
                notes = row.getText(Instances.DESCRIPTION),
            ) to row.getText(Instances.OWNER_ACCOUNT)
        }.filterNotNull().sortedBy { (event, _) -> event.timing.startMs }.take(limit).map { (event, owner) -> event.copy(guestCount = store.countGuests(event.id, owner)) }
    }

    private companion object {
        val COLUMNS = listOf(
            Instances.EVENT_ID, Instances.CALENDAR_ID, Instances.TITLE, Instances.BEGIN, Instances.END, Instances.ALL_DAY, Instances.EVENT_TIMEZONE,
            Instances.RRULE, Instances.RDATE, Instances.STATUS, Instances.OWNER_ACCOUNT, Instances.EVENT_LOCATION, Instances.DESCRIPTION,
        )
    }
}
