package receptor.core.modules

object ModuleQuote {
    fun singleLine(text: String, maxCodePoints: Int): String {
        require(maxCodePoints > 0) { "maxCodePoints must be positive" }
        val trimmed = text.mapNotNull { character ->
            when {
                character.isISOControl() || character == '\u2028' || character == '\u2029' -> ' '
                character.isBidiControl() -> null
                else -> character
            }
        }.joinToString("").trim()
        if (trimmed.codePointCount(0, trimmed.length) <= maxCodePoints) return trimmed
        val end = trimmed.offsetByCodePoints(0, maxCodePoints)
        return trimmed.substring(0, end).trimEnd() + "…"
    }

    private fun Char.isBidiControl(): Boolean =
        this in '\u202A'..'\u202E' || this in '\u2066'..'\u2069' || this == '\u061C' ||
            this == '\u200E' || this == '\u200F'
}
