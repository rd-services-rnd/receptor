package receptor.core.shared

import receptor.core.cli.UsageException
import receptor.core.policy.Redact

object PhotoTextSearch {
    const val MAX_SNIPPET_CHARS = 120
    private val spaces = Regex("\\s+")
    private const val BEFORE_WORD = "(?<![\\p{L}\\p{N}])"
    private const val AFTER_WORD = "(?![\\p{L}\\p{N}])"

    fun parseQueryTerms(query: String): List<String> = query.trim().split(spaces).filter(String::isNotEmpty)
        .ifEmpty { throw UsageException("--text needs at least one word") }

    fun findSnippet(rawText: String, queryTerms: List<String>, maxChars: Int = MAX_SNIPPET_CHARS): String? {
        val redacted = Redact.codes(rawText) ?: return null
        val text = spaces.replace(redacted, " ").trim()
        if (text.isEmpty() || queryTerms.isEmpty() || maxChars <= 0) return null
        var earliest: IntRange? = null
        for (term in queryTerms) {
            if (term.isEmpty()) return null
            val before = if (term.first().isLetterOrDigit()) BEFORE_WORD else ""
            val after = if (term.last().isLetterOrDigit()) AFTER_WORD else ""
            val match = Regex("(?iu)$before${Regex.escape(term)}$after").find(text) ?: return null
            if (earliest == null || match.range.first < earliest.first) earliest = match.range
        }
        if (text.length <= maxChars) return text
        return excerpt(text, checkNotNull(earliest), maxChars)
    }

    private fun excerpt(text: String, match: IntRange, maxChars: Int): String {
        val length = match.last - match.first + 1
        if (length == maxChars - 1) {
            val term = text.substring(match)
            return if (match.first == 0) "$term…" else "…$term"
        }
        if (length >= maxChars) {
            val end = match.first + maxChars
            return text.substring(match.first, if (text[end - 1].isHighSurrogate()) end - 1 else end)
        }
        val room = maxChars - 2
        var start = (match.first - (room - length) / 2).coerceIn(0, text.length - room)
        var end = start + room
        if (start == 0) end++ else if (end == text.length) start--
        if (start > 0 && text[start - 1] != ' ') {
            val space = text.indexOf(' ', start)
            if (space in start until match.first) start = space + 1
        }
        if (end < text.length && text[end] != ' ') {
            val space = text.lastIndexOf(' ', end - 1)
            if (space > match.last) end = space
        }
        if (text[start].isLowSurrogate()) start++
        if (text[end - 1].isHighSurrogate()) end--
        val prefix = if (start > 0) "…" else ""
        val suffix = if (end < text.length) "…" else ""
        return prefix + text.substring(start, end).trim() + suffix
    }
}
