package receptor.core.apps

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

class UsageDays(private val zone: ZoneId, private val toAppKind: (packageName: String) -> UsageAppKind) {
    fun build(events: List<UsageEvent>, first: LocalDate, nowMs: Long): List<UsageDay> {
        val ordered = events.sortedBy { it.atMs }
        val knownFromMs = ordered.firstOrNull()?.atMs ?: return emptyList()
        val use = PhoneUse.read(ordered, nowMs)
        val hasLock = ordered.any { it.kind == UsageEventKind.UNLOCKED }
        val today = toDate(nowMs)
        return generateSequence(maxOf(first, toDate(knownFromMs))) { it.plusDays(1) }.takeWhile { it <= today }
            .map { buildDay(it, use, hasLock, isComplete = knownFromMs <= toStartMs(it) && it < today) }
            .toList()
    }

    private fun buildDay(date: LocalDate, use: PhoneUse, hasLock: Boolean, isComplete: Boolean): UsageDay {
        val counted = use.stretches.filter { toAppKind(it.packageName) == UsageAppKind.APP }
        val startMs = toStartMs(date)
        val hours = listHourStarts(date).map { start ->
            UsageDay.Hour(start.hour, counted.sumOf { it.countMsBetween(start.toInstant().toEpochMilli(), toNextHour(start).toInstant().toEpochMilli()) })
        }
        val unlocks = use.unlocks.filter { it.atMs in startMs until toStartMs(date.plusDays(1)) }
        return UsageDay(
            date, isComplete,
            appMs = hours.sumOf { it.appMs },
            unlocks = unlocks.size.takeIf { hasLock },
            quickChecks = unlocks.count { it.isQuickCheck }.takeIf { hasLock },
            busiestHours = hours.filter { it.appMs >= MINUTE_MS }.sortedByDescending { it.appMs }.take(MAX_HOURS),
            openedFirst = unlocks.mapNotNull { it.findFirstApp(toAppKind) }.groupingBy { it }.eachCount()
                .map { UsageDay.OpenedFirst(it.key, it.value) }.sortedByDescending { it.times }.take(MAX_OPENED_FIRST),
        )
    }

    private fun listHourStarts(date: LocalDate): List<ZonedDateTime> =
        generateSequence(date.atStartOfDay(zone), ::toNextHour).takeWhile { it.toLocalDate() == date }.toList()

    private fun toNextHour(start: ZonedDateTime): ZonedDateTime = start.plusHours(1).truncatedTo(ChronoUnit.HOURS)

    private fun toDate(atMs: Long): LocalDate = Instant.ofEpochMilli(atMs).atZone(zone).toLocalDate()

    private fun toStartMs(date: LocalDate): Long = date.atStartOfDay(zone).toInstant().toEpochMilli()

    companion object {
        const val MINUTE_MS = 60_000L
        const val MAX_HOURS = 3
        const val MAX_OPENED_FIRST = 5
    }
}
