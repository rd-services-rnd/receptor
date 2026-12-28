package app.receptor.broker.events

import app.receptor.broker.R
import androidx.annotation.StringRes
import java.time.DayOfWeek
import java.time.LocalTime
import receptor.core.events.CronDays
import receptor.core.events.CronShape
import receptor.core.toAndList

internal fun toScheduleText(shape: CronShape, getText: (Int, List<Any>) -> String, clockText: (LocalTime) -> String): String {
    fun dayName(day: DayOfWeek) = getText(toDayText(day), emptyList())
    return when (shape) {
        is CronShape.EveryMinutes -> getText(R.string.connections_cron_minutes, listOf(shape.minutes.toString()))
        is CronShape.Hourly -> getText(R.string.connections_cron_hourly, listOf("%02d".format(shape.minute)))
        is CronShape.AtMinutes -> getText(R.string.connections_cron_at_minutes, listOf(shape.minutes.map { ":%02d".format(it) }.toAndList()))
        is CronShape.AtTime -> {
            val time = clockText(LocalTime.of(shape.hour, shape.minute))
            when (val days = shape.days) {
                CronDays.Every -> getText(R.string.connections_cron_daily, listOf(time))
                CronDays.Weekdays -> getText(R.string.connections_cron_weekdays, listOf(time))
                CronDays.Weekends -> getText(R.string.connections_cron_weekends, listOf(time))
                is CronDays.One -> getText(R.string.connections_cron_weekly, listOf(dayName(days.day), time))
                is CronDays.Range -> getText(R.string.connections_cron_day_range, listOf(dayName(days.first), dayName(days.last), time))
            }
        }
        CronShape.Custom -> getText(R.string.connections_cron_schedule, emptyList())
    }
}

@StringRes
private fun toDayText(day: DayOfWeek): Int = when (day) {
    DayOfWeek.MONDAY -> R.string.connections_day_monday
    DayOfWeek.TUESDAY -> R.string.connections_day_tuesday
    DayOfWeek.WEDNESDAY -> R.string.connections_day_wednesday
    DayOfWeek.THURSDAY -> R.string.connections_day_thursday
    DayOfWeek.FRIDAY -> R.string.connections_day_friday
    DayOfWeek.SATURDAY -> R.string.connections_day_saturday
    DayOfWeek.SUNDAY -> R.string.connections_day_sunday
}
