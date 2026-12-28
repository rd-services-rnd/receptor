package receptor.core.changes

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import receptor.core.activity.ActivityItem
import receptor.core.audit.AuditAction
import receptor.core.audit.AuditLog
import receptor.core.cli.Call
import receptor.core.cli.Description
import receptor.core.cli.Opt
import receptor.core.cli.Reason
import receptor.core.cli.Reasons
import receptor.core.cli.UsageException
import receptor.core.policy.Redact

private const val NOUN = "event"
private const val EVENT = "Event"
private const val UNTITLED = "Untitled event"
private const val TITLE = "title"
private const val LOCATION = "location"
private const val NOTES = "notes"
private const val CALENDAR = "calendar"
private const val CLEARS = " (\"\" clears it)"
private const val FIND_DETAILS = """
The id comes from 'receptor calendar events'. A repeating event needs --occurrence or --series. Guests may be told about a change.
"""

private val TITLE_OPTION = Opt(TITLE, "TEXT", "title")

private fun listDetailOptions(ending: String = "") = listOf(Opt(LOCATION, "TEXT", "place$ending"), Opt(NOTES, "TEXT", "notes$ending"))

private fun buildItem(event: CalendarEvent, time: ItemTimeText): String =
    "${ItemText.toShownLine(event.title.ifEmpty { UNTITLED })}, ${time.buildFirstDay(event.timing)}"

private fun listTimingFacts(timing: EventTiming, time: ItemTimeText) = listFacts(
    "Starts" to time.buildStart(timing), "Ends" to time.buildEnd(timing), "All day" to if (timing.isAllDay) "Yes" else "",
)

private fun buildScope(target: EventTarget, keepsChangedDates: Boolean): String = when (target) {
    is EventTarget.Single -> ""
    is EventTarget.Occurrence -> "Only this event"
    is EventTarget.Series -> if (keepsChangedDates) "Every event except dates you’ve changed" else "Every event in the series"
}

private fun buildGuestText(event: CalendarEvent): String = when (event.guestCount) {
    0 -> ""
    1 -> "1 guest, who may be told"
    else -> "${event.guestCount} guests, who may be told"
}

private fun buildResult(id: Long, title: String) = JsonObject(mapOf(ItemChangeCommand.ID to JsonPrimitive(id), TITLE to JsonPrimitive(Redact.codes(title))))

class CalendarAdd(audit: () -> AuditLog, private val store: EventStore, private val time: () -> ItemTimeText) :
    ItemChangeCommand(audit, AuditAction.CALENDAR_ADD) {
    override val summary = "Add an event"
    override val options = listOf(TITLE_OPTION) + EventTiming.OPTIONS +
        Opt(CALENDAR, "ID", "calendar to add it to (default the main one)") + listDetailOptions()

    override fun findActivityItem(id: Long) = ActivityItem.Event(id)

    override fun prepare(call: Call): PreparedChange {
        requireNoPositionals(call)
        val args = call.args
        val time = time()
        val title = ItemText.parseRequiredLine(args.opt(TITLE) ?: throw UsageException("missing --$TITLE"), TITLE)
        val timing = EventTiming.parseNew(args, time.zone)
        val location = ItemText.parseLine(args.opt(LOCATION).orEmpty(), LOCATION)
        val notes = ItemText.parseNotes(args.opt(NOTES).orEmpty(), NOTES)
        val calendar = requireCalendar(args.opt(CALENDAR))
        val fields = listFacts(EVENT to title) + listTimingFacts(timing, time) + listFacts(
            "Calendar" to toShownCalendar(calendar), "Location" to location, "Notes" to notes,
        )
        val description = Description("Add an event", fields, done = "Added an event: $title", change = ItemChangeKind.ADD)
        return PreparedChange(description, title, calendar.toString()) {
            ChangeCheck.requireSame(store.listCalendars().firstOrNull { it.id == calendar.id }, calendar, CALENDAR)
            buildResult(store.add(EventDraft(calendar.id, title, timing, location, notes)), title)
        }
    }

    private fun requireCalendar(text: String?): CalendarInfo {
        val calendars = store.listCalendars()
        if (text != null) {
            val id = text.toLongOrNull() ?: throw UsageException("--$CALENDAR needs a calendar id, got '$text'")
            val calendar = calendars.firstOrNull { it.id == id } ?: throw ChangeCheck.buildMissing(CALENDAR, id, CALENDARS_HINT)
            return calendar.also { if (!it.canChange) throw ChangeCheck.buildUnchangeable(CALENDAR) }
        }
        val writable = calendars.filter { it.canChange }
        return writable.filter { it.isPrimary }.singleOrNull() ?: writable.singleOrNull()
            ?: throw if (writable.isEmpty()) Reasons.fail(Reason.NOT_FOUND, "This phone has no calendar that can be changed.")
            else Reasons.fail(Reason.AMBIGUOUS, "This phone has more than one calendar.", "Name one with --$CALENDAR ID. $CALENDARS_HINT")
    }

    private companion object {
        const val CALENDARS_HINT = "Find ids with receptor calendar list."
    }
}

private fun toShownCalendar(calendar: CalendarInfo): String =
    listOf(calendar.title, calendar.account).filter { it.isNotEmpty() }.distinct().joinToString("\n", transform = ItemText::toShownLine)

class CalendarEdit(audit: () -> AuditLog, private val store: EventStore, private val time: () -> ItemTimeText) :
    ItemChangeCommand(audit, AuditAction.CALENDAR_EDIT) {
    override val usage = "<id>"
    override val summary = "Change an event"
    override val details = FIND_DETAILS.trim()
    override val options = listOf(TITLE_OPTION) + EventTiming.OPTIONS + listDetailOptions(CLEARS) + EventTarget.OPTIONS

    override fun findActivityItem(id: Long) = ActivityItem.Event(id)

    override fun prepare(call: Call): PreparedChange {
        val args = call.args
        val time = time()
        val title = args.opt(TITLE)?.let { ItemText.parseRequiredLine(it, TITLE) }
        val location = args.opt(LOCATION)?.let { ItemText.parseLine(it, LOCATION) }
        val notes = args.opt(NOTES)?.let { ItemText.parseNotes(it, NOTES) }
        if (title == null && location == null && notes == null && !EventTiming.hasAny(args)) throw UsageException("name at least one thing to change")
        val target = EventTarget.parse(parseId(call), args, time.zone)
        val event = EventTarget.requireEvent(store, target)
        val isSeries = target is EventTarget.Series
        val timing = if (isSeries) EventTiming.parseSeriesEdit(args, event.timing, time.zone) else EventTiming.parseEdit(args, event.timing, time.zone)
        val movesTime = timing != event.timing
        if (isSeries && movesTime) SeriesTimeCheck.requireMovable(event, time.zone)
        val changes = listChanges(Triple("Title", ItemText.toShownLine(event.title), title ?: ItemText.toShownLine(event.title))) +
            listTimingChanges(event.timing, timing, isSeries, time) +
            listChanges(
                Triple("Location", ItemText.toShownLine(event.location), location ?: ItemText.toShownLine(event.location)),
                Triple("Notes", ItemText.toShownNotes(event.notes), notes ?: ItemText.toShownNotes(event.notes)),
            )
        if (changes.isEmpty()) throw ChangeCheck.buildNothingToChange(NOUN)
        val item = buildItem(event, time)
        val fields = listFacts(EVENT to item, "Applies to" to buildScope(target, event.dates.changedCount > 0)) + changes +
            listFacts("Guests" to buildGuestText(event), "Calendar" to toShownCalendar(event.calendar))
        val description = Description("Edit an event", fields, done = "Edited an event: $item", change = ItemChangeKind.EDIT)
        return PreparedChange(description, item, event.toString()) {
            ChangeCheck.requireSame(store.find(target), event, NOUN)
            buildResult(store.edit(target, EventEdits(title, timing.takeIf { movesTime }, location, notes)), title ?: event.title)
        }
    }

    private fun listTimingChanges(before: EventTiming, after: EventTiming, isSeries: Boolean, time: ItemTimeText): List<Pair<String, String>> {
        if (isSeries) return listChanges(
            Triple("Starts", time.buildStartClock(before), time.buildStartClock(after)), Triple("Ends", time.buildEndClock(before), time.buildEndClock(after)),
        )
        return listChanges(
            Triple("Starts", time.buildStart(before), time.buildStart(after)), Triple("Ends", time.buildEnd(before), time.buildEnd(after)),
            Triple("All day", toYesOrNo(before.isAllDay), toYesOrNo(after.isAllDay)), Triple("Time zone", findZoneText(before), findZoneText(after)),
        )
    }

    private fun toYesOrNo(value: Boolean) = if (value) "Yes" else "No"

    private fun findZoneText(timing: EventTiming) = if (timing.isAllDay) "" else timing.zoneId
}

class CalendarDelete(audit: () -> AuditLog, private val store: EventStore, private val time: () -> ItemTimeText) :
    ItemChangeCommand(audit, AuditAction.CALENDAR_DELETE) {
    override val usage = "<id>"
    override val summary = "Delete an event"
    override val details = FIND_DETAILS.trim()
    override val options = EventTarget.OPTIONS

    override fun prepare(call: Call): PreparedChange {
        val time = time()
        val target = EventTarget.parse(parseId(call), call.args, time.zone)
        val event = EventTarget.requireEvent(store, target)
        val item = buildItem(event, time)
        val fields = listFacts(EVENT to item, "Applies to" to buildScope(target, keepsChangedDates = false)) + listTimingFacts(event.timing, time) + listFacts(
            "Repeats" to event.repeats?.toText().orEmpty(), "Guests" to buildGuestText(event), "Calendar" to toShownCalendar(event.calendar),
            "Location" to ItemText.toShownLine(event.location), "Notes" to ItemText.toShownNotes(event.notes),
        )
        val description = Description("Delete an event", fields, done = "Deleted an event: $item", change = ItemChangeKind.DELETE)
        return PreparedChange(description, item, event.toString()) {
            ChangeCheck.requireSame(store.find(target), event, NOUN)
            store.delete(target)
            JsonObject(mapOf(ID to JsonPrimitive(event.id), DELETED to JsonPrimitive(true)))
        }
    }
}
