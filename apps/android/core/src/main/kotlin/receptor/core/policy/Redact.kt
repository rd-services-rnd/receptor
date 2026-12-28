package receptor.core.policy

object Redact {
    private val hint = Regex(
        "(code|otp|one[- ]time|verif|passcode|pass code|security|2fa|two[- ]factor|authenticat|login|log in|sign[- ]in|pin\\b|kode|código|code de)",
        RegexOption.IGNORE_CASE,
    )
    private val code = Regex("(?<!\\w)(?<!\\d[.,/:-])(?:\\d[ \\u00a0\\u202f\\u2011\\u2013-]?){3,7}\\d(?!\\w|[.,/:-]\\d|\\s?(?:%|am|pm|kg|km|mins?|hours?|days?)\\b)", RegexOption.IGNORE_CASE)
    private val alnum = Regex("(?<![\\w-])(?=[A-Z0-9-]{6,10}(?![\\w-]))(?=[^\\s]*\\d)(?=[^\\s]*[A-Z])[A-Z0-9]{3,5}-?[A-Z0-9]{3,5}(?![\\w-])")

    private val bareCode = Regex("(?:[A-Za-z]{1,3}-)?\\d(?:[ -]?\\d){5,7}")
    private const val LABELS_BEFORE = 3
    private const val LABELS_AFTER = 1

    const val MARK = "[code hidden]"

    @Volatile var showCodes: () -> Boolean = { false }

    fun codes(text: String?): String? = codes(text, listOf(text))

    fun codes(text: String?, shownTogether: Iterable<String?>): String? {
        if (text == null || !mentionsCode(shownTogether) || showCodes()) return text
        return replaceCodes(text)
    }

    fun mentionsCode(texts: Iterable<String?>): Boolean = texts.any { it != null && hint.containsMatchIn(it) }

    fun hideCodes(text: String): String = if (hint.containsMatchIn(text)) replaceCodes(text) else text

    fun findCodes(texts: Iterable<String?>): List<String> {
        if (!mentionsCode(texts)) return emptyList()
        return buildList {
            for (text in texts) replaceCodes(text ?: continue) {
                add(it.value)
                MARK
            }
        }
    }

    fun findCodesBesideLabels(textsInOrder: List<String>): List<String> {
        val texts = textsInOrder.map(String::trim).filter(String::isNotEmpty)
        return texts.filterIndexed { i, text ->
            bareCode.matches(text) && mentionsCode(texts.subList(maxOf(0, i - LABELS_BEFORE), minOf(texts.size, i + LABELS_AFTER + 1)))
        }
    }

    private fun replaceCodes(text: String, replacement: (MatchResult) -> String = { MARK }): String =
        alnum.replace(code.replace(text, replacement), replacement)

    fun wouldHideCode(text: String?): Boolean = codes(text) != text
}
