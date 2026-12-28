package receptor.core.events

import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

class Cron private constructor(
    private val minutes: Set<Int>,
    private val hours: Set<Int>,
    private val days: Set<Int>,
    private val months: Set<Int>,
    private val weekdays: Set<Int>,
    private val anyDay: Boolean,
    private val anyWeekday: Boolean,
    val text: String,
) {
    fun next(after: ZonedDateTime): ZonedDateTime? {
        var t = after.truncatedTo(ChronoUnit.MINUTES).plusMinutes(1)
        val limit = after.plusYears(5)
        while (t.isBefore(limit)) {
            if (t.monthValue !in months) { t = t.withDayOfMonth(1).withHour(0).withMinute(0).plusMonths(1); continue }
            if (!dayMatches(t)) { t = t.withHour(0).withMinute(0).plusDays(1); continue }
            if (t.hour !in hours) { t = t.withMinute(0).plusHours(1); continue }
            if (t.minute !in minutes) { t = t.plusMinutes(1); continue }
            return t
        }
        return null
    }

    fun next(afterMs: Long, zone: ZoneId = ZoneId.systemDefault()): Long? =
        next(ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(afterMs), zone))?.toInstant()?.toEpochMilli()

    private fun dayMatches(t: ZonedDateTime): Boolean {
        val dom = t.dayOfMonth in days
        val dow = (t.dayOfWeek.value % 7) in weekdays
        return when {
            anyDay && anyWeekday -> true
            anyDay -> dow
            anyWeekday -> dom
            else -> dom || dow
        }
    }

    companion object {
        private val MONTHS = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
        internal val WEEKDAY_NAMES = listOf("sun", "mon", "tue", "wed", "thu", "fri", "sat")

        fun parse(text: String): Cron {
            val f = text.trim().split(Regex("\\s+"))
            require(f.size == 5) { "cron needs 5 fields: minute hour day month weekday, e.g. '0 8 * * mon-fri'" }
            val weekdays = field(f[4], 0, 7, WEEKDAY_NAMES).map { it % 7 }.toSet()
            return Cron(
                field(f[0], 0, 59), field(f[1], 0, 23), field(f[2], 1, 31), field(f[3], 1, 12, MONTHS, offset = 1), weekdays,
                anyDay = f[2] == "*", anyWeekday = f[4] == "*", text = text.trim(),
            )
        }

        private fun field(s: String, min: Int, max: Int, names: List<String> = emptyList(), offset: Int = 0): Set<Int> =
            s.split(',').flatMap { part ->
                val range = part.substringBefore('/')
                val step = if ('/' in part) part.substringAfter('/').toIntOrNull() else 1
                require(step != null && step >= 1) { "bad step in '$part'" }
                val (lo, hi) = when {
                    range == "*" -> min to max
                    '-' in range -> range.split('-').let {
                        require(it.size == 2) { "bad range in '$part'" }
                        value(it[0], names, offset) to value(it[1], names, offset)
                    }
                    else -> value(range, names, offset).let { it to (if ('/' in part) max else it) }
                }
                require(lo in min..max && hi in min..max && lo <= hi) { "'$part' is out of range $min-$max" }
                (lo..hi step step).toList()
            }.toSet()

        private fun value(s: String, names: List<String>, offset: Int): Int {
            val i = names.indexOf(s.lowercase())
            return if (i >= 0) i + offset else requireNotNull(s.toIntOrNull()) { "'$s' isn't a number" }
        }
    }
}
