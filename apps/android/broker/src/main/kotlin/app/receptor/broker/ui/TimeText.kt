package app.receptor.broker.ui

import android.content.Context
import android.text.format.DateFormat
import app.receptor.broker.R
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAccessor
import java.util.Locale

private val zone: ZoneId get() = ZoneId.systemDefault()
private fun localDate(t: Long): LocalDate = Instant.ofEpochMilli(t).atZone(zone).toLocalDate()

fun clock(context: Context, t: Long): String = toClockText(Instant.ofEpochMilli(t).atZone(zone), DateFormat.is24HourFormat(context))

fun clockAt(context: Context, time: LocalTime): String = toClockText(time, DateFormat.is24HourFormat(context))

internal fun toClockText(time: TemporalAccessor, is24Hour: Boolean): String {
    val pattern = if (is24Hour) "HH:mm" else "h:mm a"
    return DateTimeFormatter.ofPattern(pattern, Locale.getDefault()).format(time)
}

fun clockOnDay(context: Context, t: Long): String = buildClockOnDay(t, clock(context, t), context::getStringWithArgs)

internal fun buildClockOnDay(t: Long, clock: String, getText: (Int, List<Any>) -> String): String =
    if (isToday(t)) clock else getText(R.string.common_time_on_date, listOf(clock, date(t)))

fun clockSeconds(context: Context, t: Long): String {
    val pattern = if (DateFormat.is24HourFormat(context)) "HH:mm:ss" else "h:mm:ss a"
    return DateTimeFormatter.ofPattern(pattern, Locale.getDefault()).format(Instant.ofEpochMilli(t).atZone(zone))
}

fun date(t: Long): String = date(t, LocalDate.now(zone))

internal fun date(t: Long, today: LocalDate): String {
    val d = localDate(t)
    val pattern = if (d.year == today.year) "d MMM" else "d MMM yyyy"
    return DateTimeFormatter.ofPattern(pattern, Locale.getDefault()).format(d)
}

fun weekdayDate(t: Long): String {
    val d = localDate(t)
    val pattern = if (d.year == LocalDate.now(zone).year) "EEE d MMM" else "EEE d MMM yyyy"
    return DateTimeFormatter.ofPattern(pattern, Locale.getDefault()).format(d)
}

fun dayHeading(t: Long, getText: (Int, List<Any>) -> String): String {
    val d = localDate(t)
    val today = LocalDate.now(zone)
    return when (d) {
        today -> getText(R.string.common_today_heading, emptyList())
        today.minusDays(1) -> getText(R.string.common_yesterday_heading, emptyList())
        else -> weekdayDate(t)
    }
}

fun sameDay(a: Long, b: Long) = localDate(a) == localDate(b)
fun isToday(t: Long, today: LocalDate = LocalDate.now(zone)) = localDate(t) == today

fun ago(t: Long, getText: (Int, List<Any>) -> String): String {
    val s = (System.currentTimeMillis() - t) / 1000
    return when {
        s < 60 -> getText(R.string.common_just_now, emptyList())
        s < 3600 -> getText(R.string.common_minutes_ago, listOf(s / 60))
        isToday(t) -> (s / 3600).let { if (it == 1L) getText(R.string.common_hours_ago_one, emptyList()) else getText(R.string.common_hours_ago_other, listOf(it)) }
        localDate(t) == LocalDate.now(zone).minusDays(1) -> getText(R.string.common_yesterday, emptyList())
        else -> date(t)
    }
}

fun dayWord(t: Long, getText: (Int, List<Any>) -> String): String = when {
    isToday(t) -> getText(R.string.common_today, emptyList())
    localDate(t) == LocalDate.now(zone).minusDays(1) -> getText(R.string.common_yesterday, emptyList())
    else -> date(t)
}

fun span(ms: Long, getText: (Int, List<Any>) -> String): String {
    val s = ms / 1000
    return when {
        s < 60 -> getText(R.string.common_span_seconds, listOf(s))
        s < 3600 -> getText(R.string.common_span_minutes, listOf(s / 60))
        s < 86_400 -> (s / 3600).let { if (it == 1L) getText(R.string.common_span_hours_one, emptyList()) else getText(R.string.common_span_hours_other, listOf(it)) }
        else -> (s / 86_400).let { if (it == 1L) getText(R.string.common_span_days_one, emptyList()) else getText(R.string.common_span_days_other, listOf(it)) }
    }
}

fun count(n: Long): String = NumberFormat.getIntegerInstance(Locale.getDefault()).format(n)

internal fun Context.secondsWords(ms: Long): String =
    if (ms < 10_000) getString(R.string.feed_seconds_tenths).format(Locale.UK, ms / 1000.0)
    else getString(R.string.feed_seconds, ((ms + 500) / 1000).toString())

internal fun Context.historyDuration(ms: Long): String = when {
    ms < 60_000 -> secondsWords(ms)
    ms < 3_600_000 -> getString(R.string.connection_history_minutes, ms / 60_000)
    else -> getString(R.string.connection_history_hours, ms / 3_600_000)
}
