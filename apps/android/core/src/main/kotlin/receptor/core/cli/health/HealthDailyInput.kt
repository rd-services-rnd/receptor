package receptor.core.cli.health

import receptor.core.Exit
import receptor.core.cli.SinceTime
import receptor.core.cli.Args
import receptor.core.cli.CommandFailure
import receptor.core.cli.parseArgument
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

class HealthDailyInput private constructor(
    val name: String,
    val type: Result<Type>,
    private val first: Result<Day>,
    private val last: Result<Day>,
) {
    class Type private constructor(val name: String) {
        companion object {
            fun parse(args: Args, types: Set<String>): Type {
                val name = args.positional(0, "type (${types.joinToString(", ")})")
                if (name !in types) throw CommandFailure(Exit.USAGE, "no daily totals for '$name'; use ${types.joinToString(", ")}")
                return Type(name)
            }
        }
    }

    class Range(val first: LocalDate, val last: LocalDate)

    private sealed interface Day {
        fun toDate(today: LocalDate, zone: ZoneId, now: () -> Long, timeZone: () -> ZoneId): LocalDate

        class BeforeToday(private val days: Long) : Day {
            override fun toDate(today: LocalDate, zone: ZoneId, now: () -> Long, timeZone: () -> ZoneId): LocalDate = today.minusDays(days)
        }

        class At(private val time: SinceTime) : Day {
            override fun toDate(today: LocalDate, zone: ZoneId, now: () -> Long, timeZone: () -> ZoneId): LocalDate =
                time.toInstant(now, timeZone).atZone(zone).toLocalDate()
        }
    }

    fun toRange(today: LocalDate, zone: ZoneId, now: () -> Long, timeZone: () -> ZoneId): Range {
        val first = first.getOrThrow().toDate(today, zone, now, timeZone)
        val last = last.getOrThrow().toDate(today, zone, now, timeZone)
        if (last.isBefore(first)) throw CommandFailure(Exit.USAGE, "--until is before --since")
        if (ChronoUnit.DAYS.between(first, last) > MAX_DAYS) throw CommandFailure(Exit.USAGE, "at most a year at a time")
        return Range(first, last)
    }

    companion object {
        private const val DEFAULT_DAYS_BEFORE_TODAY = 6L
        private const val MAX_DAYS = 366L

        fun parse(args: Args, types: Set<String>, recordInputFailure: (String) -> Unit) = HealthDailyInput(
            args.positionals.firstOrNull().orEmpty(),
            parseArgument(recordInputFailure) { Type.parse(args, types) },
            parseArgument(recordInputFailure) { args.opt("since")?.let { Day.At(SinceTime.parse(it, recordInputFailure = recordInputFailure)) } ?: Day.BeforeToday(DEFAULT_DAYS_BEFORE_TODAY) },
            parseArgument(recordInputFailure) { args.opt("until")?.let { Day.At(SinceTime.parse(it, recordInputFailure = recordInputFailure)) } ?: Day.BeforeToday(0) },
        )
    }
}
