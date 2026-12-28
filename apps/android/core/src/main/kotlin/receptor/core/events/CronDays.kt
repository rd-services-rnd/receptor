package receptor.core.events

import java.time.DayOfWeek

sealed interface CronDays {
    data object Every : CronDays
    data object Weekdays : CronDays
    data object Weekends : CronDays
    data class One(val day: DayOfWeek) : CronDays
    data class Range(val first: DayOfWeek, val last: DayOfWeek) : CronDays

    companion object {
        private const val ANY = "*"
        private const val SUNDAY_LAST = 7
        private val WEEKDAYS = setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY)
        private val WEEKENDS = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)

        fun toDays(weekdayField: String): CronDays? {
            if (weekdayField == ANY) return Every
            val parts = weekdayField.split(',')
            val days = parts.map { toDaySpan(it) ?: return null }
            val covered = days.flatten().toSet()
            return when {
                covered.size == DayOfWeek.entries.size -> Every
                covered == WEEKDAYS -> Weekdays
                covered == WEEKENDS -> Weekends
                covered.size == 1 -> One(covered.single())
                days.size == 1 -> Range(days.single().first(), days.single().last())
                else -> null
            }
        }

        private fun toDaySpan(part: String): List<DayOfWeek>? {
            val ends = part.split('-')
            if (ends.size > 2) return null
            val first = toCronDay(ends.first()) ?: return null
            val last = toCronDay(ends.last()) ?: return null
            if (first > last) return null
            return (first..last).map(::toDayOfWeek)
        }

        private fun toCronDay(token: String): Int? {
            val named = Cron.WEEKDAY_NAMES.indexOf(token.lowercase())
            if (named >= 0) return named
            return token.takeIf { it.isNotEmpty() && it.all(Char::isDigit) }?.toIntOrNull()?.takeIf { it in 0..SUNDAY_LAST }
        }

        private fun toDayOfWeek(cronDay: Int): DayOfWeek = DayOfWeek.of(if (cronDay % SUNDAY_LAST == 0) SUNDAY_LAST else cronDay)
    }
}
