package receptor.core.changes

data class CalendarInfo(val id: Long, val title: String, val account: String, val isPrimary: Boolean, val canChange: Boolean)

data class RepeatRule(val rule: String, val hasExtraDates: Boolean) {
    fun toText(): String {
        val unit = UNITS[findPart("FREQ")] ?: return "Yes"
        val interval = findPart("INTERVAL")?.toIntOrNull() ?: 1
        return if (interval <= 1) "Every $unit" else "Every $interval ${unit}s"
    }

    fun findPart(name: String): String? = rule.split(';').firstOrNull { it.startsWith("$name=") }?.substringAfter('=')

    private companion object {
        val UNITS = mapOf("DAILY" to "day", "WEEKLY" to "week", "MONTHLY" to "month", "YEARLY" to "year")
    }
}

data class CalendarEvent(
    val id: Long,
    val calendar: CalendarInfo,
    val title: String,
    val timing: EventTiming,
    val location: String,
    val notes: String,
    val repeats: RepeatRule?,
    val dates: SeriesDates,
    val guestCount: Int,
)

data class SeriesDates(val changedCount: Int = 0, val deletedCount: Int = 0)

data class EventDraft(val calendarId: Long, val title: String, val timing: EventTiming, val location: String, val notes: String)

data class EventEdits(val title: String?, val timing: EventTiming?, val location: String?, val notes: String?)

interface EventStore {
    fun listCalendars(): List<CalendarInfo>
    fun find(target: EventTarget): CalendarEvent?
    fun add(draft: EventDraft): Long
    fun edit(target: EventTarget, edits: EventEdits): Long
    fun delete(target: EventTarget)
}
