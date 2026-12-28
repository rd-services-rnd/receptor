package receptor.core.changes

import receptor.core.cli.Reason
import receptor.core.cli.Reasons
import java.time.DateTimeException
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

internal object SeriesTimeCheck {
    private const val HINT = "Change single dates with --${EventTarget.OCCURRENCE} TIME instead."
    private val UTC_TIME = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'")
    private val LAST_MINUTE_OF_DAY = LocalTime.of(23, 59)

    fun requireMovable(event: CalendarEvent, phoneZone: ZoneId) {
        val repeats = checkNotNull(event.repeats)
        if (event.dates != SeriesDates() || repeats.hasExtraDates) {
            throw Reasons.fail(Reason.FAILED, "Dates changed or deleted on their own can't be kept. Nothing was done.", HINT)
        }
        if (!endsWithDay(repeats, EventTiming.findZone(event.timing.zoneId) ?: phoneZone)) {
            throw Reasons.fail(Reason.FAILED, "That change could remove a date from the series. Nothing was done.", HINT)
        }
    }

    private fun endsWithDay(repeats: RepeatRule, zone: ZoneId): Boolean {
        val until = repeats.findPart("UNTIL") ?: return true
        if ('T' !in until) return true
        return try {
            !LocalDateTime.parse(until, UTC_TIME).atOffset(ZoneOffset.UTC).atZoneSameInstant(zone).toLocalTime().isBefore(LAST_MINUTE_OF_DAY)
        } catch (_: DateTimeException) {
            false
        }
    }
}
