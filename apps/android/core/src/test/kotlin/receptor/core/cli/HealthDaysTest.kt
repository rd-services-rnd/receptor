package receptor.core.cli

import receptor.core.cli.health.HealthDay
import receptor.core.cli.health.HealthDays
import receptor.core.cli.health.HealthReading
import receptor.core.cli.health.HealthSession
import receptor.core.cli.health.WorkoutDay
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals

class HealthDaysTest {
    private val zone = ZoneId.of("Australia/Sydney")
    private val days = HealthDays(zone)
    private val monday = LocalDate.of(2026, 10, 5)
    private val tuesday = monday.plusDays(1)

    private fun toMs(text: String) = LocalDateTime.parse(text).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun `readings average within their local day and name each app once`() {
        val readings = listOf(
            HealthReading(toMs("2026-10-05T00:00"), 40.0, "watch"), HealthReading(toMs("2026-10-05T23:59"), 50.0, "ring"),
            HealthReading(toMs("2026-10-05T12:00"), 60.0, "watch"), HealthReading(toMs("2026-10-07T00:00"), 99.0, "watch"),
        )
        assertEquals(mapOf(monday to HealthDay(50.0, listOf("ring", "watch")), tuesday to null), days.toAverages(readings, monday, tuesday))
    }

    @Test
    fun `overlapping workouts count once and one over midnight splits between days`() {
        val sessions = listOf(
            HealthSession(toMs("2026-10-05T07:00"), toMs("2026-10-05T08:00"), "watch"), HealthSession(toMs("2026-10-05T07:30"), toMs("2026-10-05T08:30"), "phone"),
            HealthSession(toMs("2026-10-05T23:30"), toMs("2026-10-06T00:15"), "watch"), HealthSession(toMs("2026-10-05T09:00"), toMs("2026-10-05T09:00"), "watch"),
        )
        assertEquals(
            mapOf(monday to WorkoutDay(120.0, 2, listOf("phone", "watch")), tuesday to WorkoutDay(15.0, 0, listOf("watch")), tuesday.plusDays(1) to null),
            days.toWorkouts(sessions, monday, tuesday.plusDays(1)),
        )
    }

    @Test
    fun `a day that loses an hour keeps its own workouts`() {
        val clocksForward = LocalDate.of(2026, 10, 4)
        val sessions = listOf(HealthSession(toMs("2026-10-04T01:30"), toMs("2026-10-04T03:30"), "watch"))
        assertEquals(WorkoutDay(60.0, 1, listOf("watch")), days.toWorkouts(sessions, clocksForward, clocksForward)[clocksForward])
    }
}
