package receptor.core.changes

object EventDuration {
    private val WRITTEN = Regex("""\+?P(?:(\d+)W)?(?:(\d+)D)?T?(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)S)?""")
    private val UNIT_MS = listOf(604_800_000L, 86_400_000L, 3_600_000L, 60_000L, 1_000L)
    private const val MS_PER_DAY = 86_400_000L
    private const val MS_PER_SECOND = 1_000L

    fun findMs(text: String?): Long? {
        val parts = text?.let(WRITTEN::matchEntire)?.groupValues?.drop(1) ?: return null
        return parts.zip(UNIT_MS).sumOf { (count, unitMs) -> (count.toLongOrNull() ?: 0) * unitMs }
    }

    fun build(timing: EventTiming): String {
        val ms = timing.endMs - timing.startMs
        return if (timing.isAllDay) "P${ms / MS_PER_DAY}D" else "P${ms / MS_PER_SECOND}S"
    }
}
