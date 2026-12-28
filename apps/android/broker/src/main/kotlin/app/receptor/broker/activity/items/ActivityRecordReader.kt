package app.receptor.broker.activity.items

import android.Manifest
import android.content.ContentUris
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.CalendarContract
import android.provider.CalendarContract.Events
import android.provider.ContactsContract.Contacts
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.changes.findLong
import app.receptor.broker.changes.findText
import app.receptor.broker.changes.getFlag
import app.receptor.broker.changes.getText
import app.receptor.broker.changes.listRows
import app.receptor.broker.changes.readItemTimeText
import receptor.core.abilities.AbilityId
import receptor.core.activity.ActivityItem
import receptor.core.changes.EventDuration
import receptor.core.changes.EventTiming
import receptor.core.changes.ItemText

internal class ActivityRecordReader(private val app: BrokerApp) {
    fun readContact(item: ActivityItem.Contact): ActivityItemReading {
        if (!isAllowed(Manifest.permission.READ_CONTACTS)) return ActivityItemReading.AccessOff(ActivityItemLook.CONTACT, AbilityId.CONTACTS)
        val uri = ContentUris.withAppendedId(Contacts.CONTENT_URI, item.id)
        val name = app.contentResolver.listRows(uri, listOf(Contacts.DISPLAY_NAME), null, emptyList()) { it.getText(Contacts.DISPLAY_NAME) }.singleOrNull()
            ?: return ActivityItemReading.Missing(ActivityItemLook.CONTACT)
        return ActivityItemReading.Found(
            ActivityItemLook.CONTACT,
            title = ItemText.toShownLine(name).ifEmpty { app.getString(R.string.activity_item_no_name) },
            detail = app.getString(R.string.activity_item_contacts_app),
            opening = ActivityItemOpening.Viewer(Intent(Intent.ACTION_VIEW, uri)),
        )
    }

    fun readEvent(item: ActivityItem.Event): ActivityItemReading {
        if (!isAllowed(Manifest.permission.READ_CALENDAR)) return ActivityItemReading.AccessOff(ActivityItemLook.EVENT, AbilityId.CONTACTS)
        val uri = ContentUris.withAppendedId(Events.CONTENT_URI, item.id)
        val (title, timing) = app.contentResolver.listRows(uri, EVENT_COLUMNS, "${Events.DELETED}=0", emptyList()) { row ->
            val startMs = row.findLong(Events.DTSTART) ?: return@listRows null
            val isAllDay = row.getFlag(Events.ALL_DAY)
            row.getText(Events.TITLE) to EventTiming(
                startMs, row.findLong(Events.DTEND) ?: (startMs + (EventDuration.findMs(row.findText(Events.DURATION)) ?: 0)), isAllDay,
                if (isAllDay) EventTiming.ALL_DAY_ZONE else row.getText(Events.EVENT_TIMEZONE),
            )
        }.singleOrNull() ?: return ActivityItemReading.Missing(ActivityItemLook.EVENT)
        return ActivityItemReading.Found(
            ActivityItemLook.EVENT,
            title = ItemText.toShownLine(title).ifEmpty { app.getString(R.string.activity_item_untitled_event) },
            detail = readItemTimeText(app).buildStart(timing),
            opening = ActivityItemOpening.Viewer(
                Intent(Intent.ACTION_VIEW, uri)
                    .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, timing.startMs)
                    .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, timing.endMs),
            ),
        )
    }

    private fun isAllowed(permission: String): Boolean = app.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private companion object {
        val EVENT_COLUMNS = listOf(Events.TITLE, Events.DTSTART, Events.DTEND, Events.DURATION, Events.ALL_DAY, Events.EVENT_TIMEZONE)
    }
}
