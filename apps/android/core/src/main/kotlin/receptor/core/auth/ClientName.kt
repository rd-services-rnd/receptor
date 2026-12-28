package receptor.core.auth

object ClientName {
    const val LIMIT = 80

    private val HIDDEN_TYPES = setOf(
        Character.CONTROL.toInt(),
        Character.FORMAT.toInt(),
        Character.PRIVATE_USE.toInt(),
        Character.SURROGATE.toInt(),
        Character.UNASSIGNED.toInt(),
    )
    private val BREAK_TYPES = setOf(
        Character.LINE_SEPARATOR.toInt(),
        Character.PARAGRAPH_SEPARATOR.toInt(),
        Character.SPACE_SEPARATOR.toInt(),
    )
    private val SPACE_RUN = Regex(" {2,}")

    fun parse(raw: String?): String? {
        if (raw == null) return null
        val visible = buildString {
            raw.codePoints().forEach { point ->
                when {
                    Character.isWhitespace(point) || Character.getType(point) in BREAK_TYPES -> append(' ')
                    Character.getType(point) in HIDDEN_TYPES -> Unit
                    else -> appendCodePoint(point)
                }
            }
        }
        return visible.replace(SPACE_RUN, " ").trim().takeWhole(LIMIT).trim().ifEmpty { null }
    }

    private fun String.takeWhole(limit: Int): String {
        val cut = take(limit)
        return if (cut.lastOrNull()?.isHighSurrogate() == true) cut.dropLast(1) else cut
    }
}
