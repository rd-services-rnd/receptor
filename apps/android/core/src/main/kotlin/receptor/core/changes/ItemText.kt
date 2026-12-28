package receptor.core.changes

import receptor.core.cli.UsageException
import receptor.core.policy.RequestText

object ItemText {
    const val LINE_MAX_CHARS = 500
    const val NOTES_MAX_CHARS = 5_000
    private const val NONE = "None"

    fun parseLine(text: String, option: String): String {
        val trimmed = text.trim()
        if (RequestText.toVisibleLine(trimmed) != trimmed) throw UsageException("--$option has a line break or a hidden character")
        return requireLength(trimmed, option, LINE_MAX_CHARS)
    }

    fun parseRequiredLine(text: String, option: String): String =
        parseLine(text, option).ifEmpty { throw UsageException("--$option can't be empty") }

    fun parseNotes(text: String, option: String): String {
        val trimmed = text.replace("\r\n", "\n").trim()
        if (RequestText.toVisible(trimmed) != trimmed) throw UsageException("--$option has a hidden character or a long gap")
        return requireLength(trimmed, option, NOTES_MAX_CHARS)
    }

    fun toShownLine(text: String): String = shorten(RequestText.toVisibleLine(text))

    fun toShownNotes(text: String): String = shorten(RequestText.toVisible(text))

    fun toShownChange(before: String, after: String): String = "Now: ${before.ifEmpty { NONE }}\nNew: ${after.ifEmpty { NONE }}"

    private fun shorten(text: String): String =
        if (text.length <= NOTES_MAX_CHARS) text else "${text.take(NOTES_MAX_CHARS)}… and ${text.length - NOTES_MAX_CHARS} more characters"

    private fun requireLength(text: String, option: String, maxChars: Int): String {
        if (text.length > maxChars) throw UsageException("--$option can hold at most $maxChars characters")
        return text
    }
}
