package receptor.core.cli.health

import java.time.LocalDate
import java.time.ZoneId

class HealthReading(val atMs: Long, val value: Double, val source: String)

class HealthSession(val startMs: Long, val endMs: Long, val source: String)

data class HealthDay(val value: Double, val sources: List<String>)

data class WorkoutDay(val minutes: Double, val count: Int, val sources: List<String>)

class HealthDays(private val zone: ZoneId) {
    private class Span(val startMs: Long, val endMs: Long)

    fun toAverages(readings: List<HealthReading>, first: LocalDate, last: LocalDate): Map<LocalDate, HealthDay?> = listDays(first, last).associateWith { date ->
        val own = readings.filter { it.atMs in date.toSpan() }
        if (own.isEmpty()) null else HealthDay(own.map { it.value }.average(), own.map { it.source }.distinct().sorted())
    }

    fun toWorkouts(sessions: List<HealthSession>, first: LocalDate, last: LocalDate): Map<LocalDate, WorkoutDay?> {
        val merged = mergeOverlaps(sessions.filter { it.endMs > it.startMs })
        return listDays(first, last).associateWith { date ->
            val day = date.toSpan()
            val activeMs = merged.sumOf { countSharedMs(it, day) }
            if (activeMs == 0L) null else WorkoutDay(
                activeMs / MS_PER_MINUTE, merged.count { it.startMs in day },
                sessions.filter { it.startMs < day.endMs && it.endMs > day.startMs }.map { it.source }.distinct().sorted(),
            )
        }
    }

    private fun mergeOverlaps(sessions: List<HealthSession>): List<Span> = sessions.sortedBy { it.startMs }.fold(emptyList()) { merged, session ->
        val previous = merged.lastOrNull()
        if (previous == null || session.startMs >= previous.endMs) merged + Span(session.startMs, session.endMs)
        else merged.dropLast(1) + Span(previous.startMs, maxOf(previous.endMs, session.endMs))
    }

    private fun countSharedMs(span: Span, other: Span): Long = maxOf(0L, minOf(span.endMs, other.endMs) - maxOf(span.startMs, other.startMs))

    private fun listDays(first: LocalDate, last: LocalDate): List<LocalDate> = generateSequence(first) { it.plusDays(1) }.takeWhile { it <= last }.toList()

    private fun LocalDate.toSpan() = Span(toStartMs(), plusDays(1).toStartMs())

    private fun LocalDate.toStartMs() = atStartOfDay(zone).toInstant().toEpochMilli()

    private operator fun Span.contains(timeMs: Long) = timeMs in startMs until endMs

    private companion object {
        const val MS_PER_MINUTE = 60_000.0
    }
}
