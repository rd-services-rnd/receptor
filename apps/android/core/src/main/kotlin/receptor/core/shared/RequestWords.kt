package receptor.core.shared

import kotlinx.serialization.Serializable
import receptor.core.cli.UsageException
import receptor.core.policy.RequestText

@JvmInline
@Serializable
value class RequestWords private constructor(val text: String) {
    val quoted get() = "“${RequestText.toVisibleLine(text)}”"

    fun isSameAs(other: RequestWords): Boolean = text.equals(other.text, ignoreCase = true)

    companion object {
        const val MAX_CHARACTERS = 120
        const val EMPTY = "Say what you need, for example \"this year's invoices\"."
        private const val TOO_LONG = "Keep it to $MAX_CHARACTERS characters."
        private const val QUOTE_MARKS = "\"\u201C\u201D\u201E\u201F\u00AB\u00BB\uFF02"

        fun parse(raw: String, emptyText: String = EMPTY): RequestWords {
            val text = ShownName.clean(raw).map { if (it in QUOTE_MARKS) '\'' else it }.joinToString("")
            if (text.none(Char::isLetterOrDigit)) throw UsageException(emptyText)
            if (text.length > MAX_CHARACTERS) throw UsageException(TOO_LONG)
            return RequestWords(text)
        }
    }
}
