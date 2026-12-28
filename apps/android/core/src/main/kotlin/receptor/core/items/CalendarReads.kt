package receptor.core.items

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import receptor.core.changes.CalendarInfo
import receptor.core.changes.EventTarget
import receptor.core.changes.EventTiming
import receptor.core.changes.ItemChangeCommand.Companion.ID
import receptor.core.cli.Call
import receptor.core.cli.Command
import receptor.core.cli.Description
import receptor.core.cli.Opt
import receptor.core.cli.Reason
import receptor.core.cli.Reasons
import receptor.core.cli.SinceTime
import receptor.core.cli.Tier
import receptor.core.cli.Times
import receptor.core.cli.UsageException
import receptor.core.Exit
import receptor.core.policy.Redact
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

data class ListedEvent(
    val id: Long,
    val calendar: CalendarInfo,
    val title: String,
    val timing: EventTiming,
    val repeats: Boolean,
    val guestCount: Int,
    val location: String,
    val notes: String,
)

data class EventSpan(val fromMs: Long, val toMs: Long)

interface CalendarReader {
    fun listReadable(): List<CalendarInfo>
    fun listEvents(span: EventSpan, calendars: List<CalendarInfo>, limit: Int): List<ListedEvent>
}

class CalendarList(private val reader: CalendarReader, private val markUntrusted: suspend (Call) -> Unit) : Command() {
    override val name = "calendar list"
    override val summary = "Calendars on this phone"
    override val tier = Tier.READ

    override fun describe(call: Call) = Description("Read calendars", done = "Read calendars")

    override suspend fun run(call: Call): Int {
        val calendars = reader.listReadable()
        markUntrusted(call)
        call.emitList(calendars.map {
            buildItem(ID to JsonPrimitive(it.id), "title" to JsonPrimitive(Redact.codes(it.title)), "source" to toText(it.account), "writable" to JsonPrimitive(it.canChange))
        })
        return Exit.OK
    }
}

class CalendarEvents(private val reader: CalendarReader, private val getZone: () -> ZoneId, private val markUntrusted: suspend (Call) -> Unit) : Command() {
    override val name = "calendar events"
    override val summary = "Events between two times"
    override val tier = Tier.READ
    override val listing = true
    override val options = listOf(
        Opt(FROM, "WHEN", "start time (default now)"),
        Opt(TO, "WHEN", "end time (default a week after the start)"),
        Opt(CALENDAR, "ID", "only this calendar"),
    )
    override val details = "A time is 2026-10-14, 2026-10-14T09:30, or 3d for three days from now. Repeating events are listed once for each date."

    override fun describe(call: Call) = Description("Read calendar events", done = "Read calendar events")

    override suspend fun run(call: Call): Int {
        val zone = getZone()
        val span = parseSpan(call, zone)
        val calendars = listWanted(call.args.opt(CALENDAR))
        val events = ItemPage.read(call) { reader.listEvents(span, calendars, it) }
        markUntrusted(call)
        events.emit(call) { buildEvent(it, zone) }
        return Exit.OK
    }

    private fun parseSpan(call: Call, zone: ZoneId): EventSpan {
        val nowMs = call.io.clock.now()
        val fromMs = call.args.opt(FROM)?.let { parseTime(it, FROM, nowMs, zone, call.recordInputFailure) } ?: nowMs
        val toMs = call.args.opt(TO)?.let { parseTime(it, TO, nowMs, zone, call.recordInputFailure) } ?: addOrRefuse(fromMs, DEFAULT_SPAN_MS, FROM)
        if (toMs <= fromMs) throw UsageException("--$TO must come after --$FROM")
        return EventSpan(fromMs, toMs)
    }

    private fun parseTime(text: String, option: String, nowMs: Long, zone: ZoneId, recordInputFailure: (String) -> Unit): Long = when {
        text.trim() == NOW -> nowMs
        Times.isRelative(text) -> addOrRefuse(nowMs, Times.duration(text), option)
        else -> SinceTime.parse(text, recordInputFailure).toInstant({ nowMs }, { zone }).toEpochMilli()
    }

    private fun addOrRefuse(startMs: Long, spanMs: Long, option: String): Long = try {
        Math.addExact(startMs, spanMs)
    } catch (_: ArithmeticException) {
        throw UsageException("--$option is too far ahead")
    }

    private fun listWanted(id: String?): List<CalendarInfo> {
        val calendars = reader.listReadable()
        if (id == null) return calendars
        return calendars.filter { it.id.toString() == id }.ifEmpty {
            throw Reasons.fail(Reason.NOT_FOUND, "No calendar with id $id.", "Find ids with receptor calendar list.")
        }
    }

    private fun buildEvent(event: ListedEvent, zone: ZoneId): JsonObject = buildItem(
        ID to JsonPrimitive(event.id), CALENDAR to JsonPrimitive(Redact.codes(event.calendar.title)), "title" to JsonPrimitive(Redact.codes(event.title)),
        "start" to JsonPrimitive(EventClock.toStart(event.timing, zone)), "end" to JsonPrimitive(EventClock.toEnd(event.timing, zone)),
        "all_day" to JsonPrimitive(event.timing.isAllDay), "tz" to toText(event.timing.zoneId.takeUnless { event.timing.isAllDay }),
        "repeats" to JsonPrimitive(true).takeIf { event.repeats },
        EventTarget.OCCURRENCE to JsonPrimitive(EventClock.toOccurrence(event.timing, zone)).takeIf { event.repeats },
        "guests" to event.guestCount.takeIf { it > 0 }?.let(::JsonPrimitive),
        "location" to toTextWithoutCodes(event.location), "notes" to toTextWithoutCodes(event.notes),
    )

    private companion object {
        const val FROM = "from"
        const val TO = "to"
        const val CALENDAR = "calendar"
        const val NOW = "now"
        const val DEFAULT_SPAN_MS = 7 * 86_400_000L
    }
}

internal object EventClock {
    private const val LAST_SECOND_OF_DAY = 86_399L

    fun toStart(timing: EventTiming, zone: ZoneId): String =
        if (timing.isAllDay) format(timing.firstDay.atStartOfDay(zone).toInstant(), zone) else format(timing.startMs, zone)

    fun toEnd(timing: EventTiming, zone: ZoneId): String =
        if (timing.isAllDay) format(timing.lastDay.atTime(LocalTime.ofSecondOfDay(LAST_SECOND_OF_DAY)).atZone(zone).toInstant(), zone) else format(timing.endMs, zone)

    fun toOccurrence(timing: EventTiming, zone: ZoneId): String = format(timing.startMs, if (timing.isAllDay) ZoneOffset.UTC else zone)

    fun format(ms: Long, zone: ZoneId): String = format(Instant.ofEpochMilli(ms), zone)

    private fun format(time: Instant, zone: ZoneId): String = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX").format(time.atZone(zone))
}
