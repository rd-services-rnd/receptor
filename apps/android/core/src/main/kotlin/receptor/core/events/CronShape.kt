package receptor.core.events

sealed interface CronShape {
    data class EveryMinutes(val minutes: Int) : CronShape
    data class Hourly(val minute: Int) : CronShape
    data class AtMinutes(val minutes: List<Int>) : CronShape
    data class AtTime(val days: CronDays, val hour: Int, val minute: Int) : CronShape
    data object Custom : CronShape

    companion object {
        private const val ANY = "*"
        private const val EVERY = "*/"
        private const val MINUTES_IN_HOUR = 60
        private val MINUTES = 0 until MINUTES_IN_HOUR
        private val HOURS = 0..23

        fun toShape(cronText: String): CronShape {
            val fields = cronText.trim().split(Regex("\\s+"))
            if (fields.size != 5) return Custom
            val (minute, hour, dayOfMonth, month, weekday) = fields
            if (dayOfMonth != ANY || month != ANY) return Custom
            if (hour == ANY && weekday == ANY) return toHourlyShape(minute)
            val atMinute = toNumber(minute, MINUTES) ?: return Custom
            val atHour = toNumber(hour, HOURS) ?: return Custom
            val days = CronDays.toDays(weekday) ?: return Custom
            return AtTime(days, atHour, atMinute)
        }

        private fun toHourlyShape(minute: String): CronShape {
            if (minute.startsWith(EVERY)) return toNumber(minute.removePrefix(EVERY), 1..MINUTES.last)?.let(::toStepShape) ?: Custom
            return toNumber(minute, MINUTES)?.let(::Hourly) ?: Custom
        }

        private fun toStepShape(step: Int): CronShape =
            if (MINUTES_IN_HOUR % step == 0) EveryMinutes(step) else AtMinutes((MINUTES step step).toList())

        private fun toNumber(field: String, range: IntRange): Int? =
            field.takeIf { it.isNotEmpty() && it.all(Char::isDigit) }?.toIntOrNull()?.takeIf { it in range }
    }
}
