package receptor.conventions

class CStyleComments private constructor(private val source: String, private val language: Language) {
    enum class Language { GO, TYPESCRIPT }

    private var index = 0
    private var line = 1
    private val found = mutableListOf<Comment>()

    private fun startsWith(token: String) = source.startsWith(token, index)

    private fun advanceTo(end: Int) {
        val stop = minOf(end, source.length)
        for (i in index until stop) if (source[i] == '\n') line++
        index = stop
    }

    private fun scan(): List<Comment> {
        while (index < source.length) {
            when {
                startsWith("//") -> readLineComment()
                startsWith("/*") -> readBlockComment()
                startsWith("\"") || startsWith("'") -> advanceTo(endOfQuoted(index, source[index]))
                startsWith("`") -> advanceTo(endOfBacktick(index))
                language == Language.TYPESCRIPT && startsWith("/") && isRegexStart() -> advanceTo(endOfRegex(index))
                else -> advanceTo(index + 1)
            }
        }
        return found
    }

    private fun readLineComment() {
        val end = source.indexOf('\n', index).let { if (it < 0) source.length else it }
        found += Comment(Comment.Kind.LINE, line, line, source.substring(index, end))
        advanceTo(end)
    }

    private fun readBlockComment() {
        val first = line
        val close = source.indexOf("*/", index + 2)
        val end = if (close < 0) source.length else close + 2
        val text = source.substring(index, end)
        val kind = if (text.startsWith("/**") && text != "/**/") Comment.Kind.KDOC else Comment.Kind.BLOCK
        advanceTo(end)
        found += Comment(kind, first, line, text)
    }

    private fun endOfQuoted(from: Int, quote: Char): Int {
        var i = from + 1
        while (i < source.length && source[i] != quote && source[i] != '\n') {
            i += if (source[i] == '\\') 2 else 1
        }
        return if (i < source.length && source[i] == quote) i + 1 else i
    }

    private fun endOfBacktick(from: Int): Int = when (language) {
        Language.GO -> source.indexOf('`', from + 1).let { if (it < 0) source.length else it + 1 }
        Language.TYPESCRIPT -> endOfTemplate(from)
    }

    private fun endOfTemplate(from: Int): Int {
        var i = from + 1
        while (i < source.length && source[i] != '`') {
            i = when {
                source[i] == '\\' -> i + 2
                source.startsWith("\${", i) -> endOfTemplateExpression(i + 2)
                else -> i + 1
            }
        }
        return minOf(i + 1, source.length)
    }

    private fun endOfTemplateExpression(from: Int): Int {
        var depth = 1
        var i = from
        while (i < source.length && depth > 0) {
            when (source[i]) {
                '"', '\'' -> i = endOfQuoted(i, source[i])
                '`' -> i = endOfTemplate(i)
                '{' -> { depth++; i++ }
                '}' -> { depth--; i++ }
                else -> i++
            }
        }
        return i
    }

    private fun isRegexStart(): Boolean {
        var i = index - 1
        while (i >= 0 && source[i].isWhitespace()) i--
        if (i < 0) return true
        if (isPostfixIncrementOrDecrement(i)) return false
        if (source[i] in REGEX_FOLLOWS) return true
        val word = source.substring(0, i + 1).takeLastWhile { it.isLetterOrDigit() || it == '_' || it == '$' }
        return word in REGEX_FOLLOWS_KEYWORD
    }

    private fun isPostfixIncrementOrDecrement(i: Int) =
        i >= 1 && (source[i] == '+' || source[i] == '-') && source[i - 1] == source[i]

    private fun endOfRegex(from: Int): Int {
        var i = from + 1
        var inClass = false
        while (i < source.length && source[i] != '\n') {
            when {
                source[i] == '\\' -> i += 2
                source[i] == '[' -> { inClass = true; i++ }
                source[i] == ']' -> { inClass = false; i++ }
                source[i] == '/' && !inClass -> return i + 1
                else -> i++
            }
        }
        return i
    }

    companion object {
        private const val REGEX_FOLLOWS = "(,=:[!&|?{};+-*%<>~^"
        private val REGEX_FOLLOWS_KEYWORD = setOf("return", "typeof", "case", "in", "of", "delete", "void", "throw", "new")

        fun parse(source: String, language: Language): List<Comment> = CStyleComments(source, language).scan()
    }
}
