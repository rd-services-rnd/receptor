package receptor.core.changes

import receptor.core.cli.Args
import receptor.core.cli.Opt
import receptor.core.cli.UsageException
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

data class EventTiming(val startMs: Long, val endMs: Long, val isAllDay: Boolean, val zoneId: String) {
    val firstDay: LocalDate get() = Instant.ofEpochMilli(startMs).atOffset(ZoneOffset.UTC).toLocalDate()
    val lastDay: LocalDate get() = Instant.ofEpochMilli(maxOf(startMs, endMs - 1)).atOffset(ZoneOffset.UTC).toLocalDate()

    companion object {
        const val START = "start"
        const val END = "end"
        const val ALL_DAY = "all-day"
        const val ZONE = "tz"
        const val ALL_DAY_ZONE = "UTC"
        private const val MS_PER_MINUTE = 60_000L
        private const val MS_PER_DAY = 86_400_000L

        val OPTIONS = listOf(
            Opt(START, "TIME", "start, e.g. 2026-10-14T09:30 (a date with --all-day)"),
            Opt(END, "TIME", "end (the last day with --all-day)"),
            Opt(ALL_DAY, null, "the event lasts whole days"),
            Opt(ZONE, "ZONE", "time zone, e.g. Australia/Melbourne (default the phone's)"),
        )

        fun parseNew(args: Args, phoneZone: ZoneId): EventTiming {
            val start = args.opt(START) ?: throw UsageException("missing --$START")
            if (args.flag(ALL_DAY)) return parseAllDay(args, start)
            val end = args.opt(END) ?: throw UsageException("missing --$END")
            return parseTimed(args, start, end, phoneZone)
        }

        fun parseEdit(args: Args, current: EventTiming, phoneZone: ZoneId): EventTiming {
            if (!hasAny(args)) return current
            val (start, end) = requireBoth(args)
            if (args.flag(ALL_DAY)) return parseAllDay(args, start)
            return parseTimed(args, start, end, if (current.isAllDay) phoneZone else findZone(current.zoneId) ?: phoneZone)
        }

        fun parseSeriesEdit(args: Args, first: EventTiming, phoneZone: ZoneId): EventTiming {
            if (args.opt(ZONE) != null || args.flag(ALL_DAY)) throw UsageException("--$ZONE and --$ALL_DAY can't be used with --${EventTarget.SERIES}")
            if (!hasAny(args)) return first
            val (start, end) = requireBoth(args)
            if (first.isAllDay) throw UsageException("this series is all day, so it has no time to change")
            val zone = findZone(first.zoneId) ?: phoneZone
            val startMs = moveClock(first.startMs, start, START, zone)
            val lengthMs = first.endMs - first.startMs
            val endMs = if (lengthMs > MS_PER_DAY) moveClock(first.endMs, end, END, zone) else findNextClock(startMs, end, zone)
            if (lengthMs < MS_PER_DAY && start.trim() == end.trim()) throw UsageException("--$END must come after --$START")
            return buildOrdered(startMs, endMs, first.zoneId)
        }

        fun hasAny(args: Args): Boolean =
            args.opt(START) != null || args.opt(END) != null || args.opt(ZONE) != null || args.flag(ALL_DAY)

        fun findZone(id: String): ZoneId? = try {
            ZoneId.of(id)
        } catch (_: DateTimeException) {
            null
        }

        private fun requireBoth(args: Args): Pair<String, String> {
            val start = args.opt(START)
            val end = args.opt(END)
            if (start == null || end == null) throw UsageException("give --$START and --$END together to change the time")
            return start to end
        }

        private fun parseTimed(args: Args, start: String, end: String, currentZone: ZoneId): EventTiming {
            val zone = args.opt(ZONE)?.let(::parseZone) ?: currentZone
            val from = WrittenTime.parse(start, START, zone)
            val to = WrittenTime.parse(end, END, zone)
            if (from !is WrittenTime.Moment || to !is WrittenTime.Moment) {
                throw UsageException("add a time to --$START and --$END, or use --$ALL_DAY")
            }
            return buildOrdered(from.ms, to.ms, zone.id)
        }

        private fun parseAllDay(args: Args, start: String): EventTiming {
            if (args.opt(ZONE) != null) throw UsageException("--$ZONE can't be used with --$ALL_DAY")
            val first = WrittenTime.parse(start, START, ZoneOffset.UTC)
            val last = WrittenTime.parse(args.opt(END) ?: start, END, ZoneOffset.UTC)
            if (first !is WrittenTime.Day || last !is WrittenTime.Day) throw UsageException("--$ALL_DAY needs dates without a time")
            if (last.date < first.date) throw UsageException("--$END can't come before --$START")
            return EventTiming(toUtcMs(first.date), toUtcMs(last.date.plusDays(1)), isAllDay = true, ALL_DAY_ZONE)
        }

        private fun parseZone(text: String): ZoneId {
            if (text !in ZoneId.getAvailableZoneIds()) throw UsageException("--$ZONE needs a time zone like Australia/Melbourne, got '$text'")
            return ZoneId.of(text)
        }

        private fun moveClock(ms: Long, clock: String, option: String, zone: ZoneId): Long {
            val day = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
            return requireOneSeriesMoment(day.atTime(WrittenTime.parseClock(clock, option)), zone, option)
        }

        private fun findNextClock(afterMs: Long, clock: String, zone: ZoneId): Long {
            val after = Instant.ofEpochMilli(afterMs).atZone(zone).toLocalDateTime()
            val sameDay = after.toLocalDate().atTime(WrittenTime.parseClock(clock, END))
            return requireOneSeriesMoment(if (sameDay > after) sameDay else sameDay.plusDays(1), zone, END)
        }

        private fun requireOneSeriesMoment(local: LocalDateTime, zone: ZoneId, option: String): Long =
            WrittenTime.requireOneMoment(local, zone, option) { "Use --${EventTarget.OCCURRENCE} to change one event instead" }

        private fun buildOrdered(startMs: Long, endMs: Long, zoneId: String): EventTiming {
            if (startMs % MS_PER_MINUTE != 0L || endMs % MS_PER_MINUTE != 0L) {
                throw UsageException("--$START and --$END are set to the minute, so leave out the seconds")
            }
            if (endMs <= startMs) throw UsageException("--$END must come after --$START")
            return EventTiming(startMs, endMs, isAllDay = false, zoneId)
        }

        private fun toUtcMs(date: LocalDate): Long = date.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
    }
}
