package receptor.core.changes

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class ItemTimeText(val zone: ZoneId, val locale: Locale, val is24Hour: Boolean) {
    fun buildFirstDay(timing: EventTiming): String =
        if (timing.isAllDay) buildDay(timing.firstDay) else buildDay(toLocal(timing.startMs, timing).toLocalDate())

    fun buildStart(timing: EventTiming): String = if (timing.isAllDay) buildDay(timing.firstDay) else buildMoment(timing.startMs, timing)

    fun buildEnd(timing: EventTiming): String = if (timing.isAllDay) buildDay(timing.lastDay) else buildMoment(timing.endMs, timing)

    fun buildStartClock(timing: EventTiming): String = buildClock(timing.startMs, timing)

    fun buildEndClock(timing: EventTiming): String = buildClock(timing.endMs, timing)

    private fun buildMoment(ms: Long, timing: EventTiming): String {
        val local = toLocal(ms, timing)
        val text = "${buildDay(local.toLocalDate())}, ${buildClock(ms, timing)}"
        val notes = listOfNotNull(
            buildZoneName(local.zone.id).takeIf { local.zone.id != zone.id },
            "UTC${format("xxx").format(local)}".takeIf { local.zone.rules.getValidOffsets(local.toLocalDateTime()).size > 1 },
        )
        return if (notes.isEmpty()) text else "$text (${notes.joinToString(", ")})"
    }

    private fun buildClock(ms: Long, timing: EventTiming): String = format(if (is24Hour) "HH:mm" else "h:mm a").format(toLocal(ms, timing))

    private fun buildDay(day: LocalDate): String = format("EEE d MMM yyyy").format(day)

    private fun toLocal(ms: Long, timing: EventTiming) = Instant.ofEpochMilli(ms).atZone(findZone(timing))

    private fun findZone(timing: EventTiming): ZoneId = EventTiming.findZone(timing.zoneId) ?: zone

    private fun format(pattern: String) = DateTimeFormatter.ofPattern(pattern, locale)

    companion object {
        fun buildZoneName(id: String): String = if ('/' in id) "${id.substringAfterLast('/').replace('_', ' ')} time" else id
    }
}
