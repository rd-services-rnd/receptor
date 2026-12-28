package receptor.core.cli

import receptor.core.catchAndRecordFailure
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

sealed interface SinceTime {
    fun toInstant(now: () -> Long, zone: () -> ZoneId): Instant

    class At(private val time: Instant) : SinceTime {
        override fun toInstant(now: () -> Long, zone: () -> ZoneId) = time
    }

    class Ago(private val durationMs: Long) : SinceTime {
        override fun toInstant(now: () -> Long, zone: () -> ZoneId): Instant = Instant.ofEpochMilli(now() - durationMs)
    }

    class LocalTime(private val time: LocalDateTime, private val invalidTime: String) : SinceTime {
        override fun toInstant(now: () -> Long, zone: () -> ZoneId): Instant = try {
            Instant.ofEpochMilli(time.atZone(zone()).toInstant().toEpochMilli())
        } catch (failure: Exception) {
            throw UsageException(invalidTime)
        }
    }

    class Day(private val date: LocalDate, private val invalidTime: String) : SinceTime {
        override fun toInstant(now: () -> Long, zone: () -> ZoneId): Instant = try {
            Instant.ofEpochMilli(date.atStartOfDay(zone()).toInstant().toEpochMilli())
        } catch (failure: Exception) {
            throw UsageException(invalidTime)
        }
    }

    companion object {
        fun parse(text: String, recordInputFailure: receptor.core.FailureRecorder): SinceTime {
            val trimmed = text.trim()
            if (Times.isRelative(text)) return Ago(Times.duration(trimmed))
            val invalidTime = "'$text' isn't a time like 2h, 2026-10-14, 2026-10-14T08:00 or 2026-10-14T08:00+11:00"
            return recordInputFailure.catchAndRecordFailure<SinceTime>("Time format probe failed") { At(Instant.ofEpochMilli(Instant.parse(trimmed).toEpochMilli())) }
                .recoverCatching { At(Instant.ofEpochMilli(java.time.OffsetDateTime.parse(trimmed).toInstant().toEpochMilli())) }
                .onFailure { recordInputFailure("Time format fallback failed") }
                .recoverCatching { LocalTime(LocalDateTime.parse(trimmed), invalidTime) }
                .onFailure { recordInputFailure("Time format fallback failed") }
                .recoverCatching { Day(LocalDate.parse(trimmed), invalidTime) }
                .getOrElse { throw UsageException(invalidTime) }
        }
    }
}
