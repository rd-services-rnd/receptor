package receptor.core.changes

import receptor.core.cli.UsageException
import java.time.DateTimeException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

sealed interface WrittenTime {
    data class Day(val date: LocalDate) : WrittenTime
    data class Moment(val ms: Long) : WrittenTime

    companion object {
        private val WRITTEN = Regex("""(\d{4}-\d{2}-\d{2})(?:[T ](\d{2}:\d{2}(?::\d{2})?)(Z|[+-]\d{2}:\d{2})?)?""")
        private val CLOCK = Regex("""\d{2}:\d{2}""")
        private val YEARS = 1900..2200

        fun parse(text: String, option: String, zone: ZoneId): WrittenTime {
            val trimmed = text.trim()
            val (day, clock, offset) = WRITTEN.matchEntire(trimmed)?.destructured ?: throw buildUnreadable(text, option)
            val date = readOrRefuse(text, option) { LocalDate.parse(day) }
            if (date.year !in YEARS) throw buildUnreadable(text, option)
            if (clock.isEmpty()) return Day(date)
            val local = LocalDateTime.of(date, readOrRefuse(text, option) { LocalTime.parse(clock) })
            if (offset.isEmpty()) return Moment(requireOneMoment(local, zone, option) { "Add an offset such as $it" })
            val zoneOffset = readOrRefuse(text, option) { ZoneOffset.of(offset) }
            return Moment(local.toInstant(zoneOffset).toEpochMilli())
        }

        fun parseClock(text: String, option: String): LocalTime {
            if (!CLOCK.matches(text.trim())) throw UsageException("--$option needs a time of day like 09:30 with --series, got '$text'")
            return try {
                LocalTime.parse(text.trim())
            } catch (_: DateTimeException) {
                throw UsageException("--$option needs a time of day like 09:30 with --series, got '$text'")
            }
        }

        fun requireOneMoment(local: LocalDateTime, zone: ZoneId, option: String, buildAdvice: (ZoneOffset) -> String): Long {
            val offsets = zone.rules.getValidOffsets(local)
            return when (offsets.size) {
                0 -> throw UsageException("--$option is a time that is skipped when the clocks change in $zone")
                1 -> local.toInstant(offsets.single()).toEpochMilli()
                else -> throw UsageException("--$option happens twice when the clocks change in $zone. ${buildAdvice(offsets.first())}")
            }
        }

        private fun <T> readOrRefuse(text: String, option: String, read: () -> T): T = try {
            read()
        } catch (_: DateTimeException) {
            throw buildUnreadable(text, option)
        }

        private fun buildUnreadable(text: String, option: String) =
            UsageException("--$option needs a date like 2026-10-14 or a time like 2026-10-14T09:30, got '$text'")
    }
}
