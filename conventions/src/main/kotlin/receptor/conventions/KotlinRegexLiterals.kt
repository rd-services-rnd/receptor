package receptor.conventions

data class RegexLiteral(val line: Int, val pattern: String)

class KotlinRegexLiterals private constructor(private val source: String) {
    private var index = 0
    private var line = 1
    private val literals = mutableListOf<RegexLiteral>()

    private fun scan(): List<RegexLiteral> {
        while (index < source.length) {
            when {
                startsWith("//") -> skipLineComment()
                startsWith("/*") -> skipBlockComment()
                startsWith("\"\"\"") -> readStandaloneString(raw = true)
                source[index] == '"' -> readStandaloneString(raw = false)
                source[index] == '\'' -> skipCharLiteral()
                consumeCallStart(REGEX_CONSTRUCTOR) -> readRegexCall(REGEX_OPTION)
                consumeCallStart(PATTERN_CLASS, COMPILE_METHOD) -> readRegexCall(PATTERN_CLASS)
                else -> advanceOne()
            }
        }
        return literals
    }

    private fun readStandaloneString(raw: Boolean) {
        val startLine = line
        val decoded = if (raw) readRawString() else readNormalString()
        attempt { readChainedToRegex(startLine, decoded) }
    }

    private fun readChainedToRegex(startLine: Int, pattern: String): Boolean {
        while (skipTriviaAndConsume('.')) {
            if (skipTriviaAndMatchWord(TO_REGEX_METHOD) && skipTriviaAndConsume('(')) {
                if (!readArgsCheckingLiteralFlag(REGEX_OPTION)) literals += RegexLiteral(startLine, pattern)
                return true
            }
            val isTransform = STRING_TRANSFORMS.any(::matchWord) && skipTriviaAndConsume('(') && skipTriviaAndConsume(')')
            if (!isTransform) return false
        }
        return false
    }

    private fun consumeCallStart(vararg words: String): Boolean = attempt {
        words.withIndex().all { (position, word) ->
            if (position == 0) matchWord(word) else skipTriviaAndConsume('.') && skipTriviaAndMatchWord(word)
        } && skipTriviaAndConsume('(')
    }

    private fun readRegexCall(flagClass: String) {
        val startLine = line
        skipTrivia()
        skipOptionalPatternLabel()
        val combined = StringBuilder()
        var hasString = false
        var hasComma = false
        var depth = 0
        while (index < source.length) {
            when {
                startsWith("//") -> skipLineComment()
                startsWith("/*") -> skipBlockComment()
                source[index].isWhitespace() -> advanceOne()
                depth == 0 && source[index] == ')' -> { advanceOne(); break }
                depth == 0 && source[index] == ',' -> { advanceOne(); hasComma = true; break }
                depth == 0 && source[index] == '+' -> advanceOne()
                depth == 0 && startsWith("\"\"\"") -> { combined.append(readRawString()); hasString = true }
                depth == 0 && source[index] == '"' -> { combined.append(readNormalString()); hasString = true }
                startsWith("\"\"\"") -> readRawString()
                source[index] == '"' -> readNormalString()
                source[index] == '\'' -> skipCharLiteral()
                source[index] == '(' || source[index] == '[' || source[index] == '{' -> {
                    if (depth == 0) combined.append(TEMPLATE)
                    depth++
                    advanceOne()
                }
                source[index] == ')' || source[index] == ']' || source[index] == '}' -> {
                    depth--
                    advanceOne()
                }
                else -> {
                    if (depth == 0) combined.append(TEMPLATE)
                    advanceOne()
                }
            }
        }
        val isLiteral = if (hasComma) readArgsCheckingLiteralFlag(flagClass) else false
        if (hasString && !isLiteral) literals += RegexLiteral(startLine, combined.toString())
    }

    private fun skipOptionalPatternLabel() {
        attempt { matchWord(PATTERN_ARGUMENT) && skipTriviaAndConsume('=') }
    }

    private fun readArgsCheckingLiteralFlag(flagClass: String): Boolean {
        var depth = 1
        var isLiteral = false
        while (index < source.length && depth > 0) {
            when {
                startsWith("//") -> skipLineComment()
                startsWith("/*") -> skipBlockComment()
                startsWith("\"\"\"") -> readRawString()
                source[index] == '"' -> readNormalString()
                source[index] == '\'' -> skipCharLiteral()
                source[index] == '(' -> { depth++; advanceOne() }
                source[index] == ')' -> { depth--; advanceOne() }
                matchWord(flagClass) -> if (skipTriviaAndConsume('.') && skipTriviaAndMatchWord(LITERAL_FLAG)) isLiteral = true
                else -> advanceOne()
            }
        }
        return isLiteral
    }

    private fun readNormalString(): String {
        val out = StringBuilder()
        advanceOne()
        while (index < source.length && source[index] != '"' && source[index] != '\n') {
            when {
                source[index] == '\\' && index + 1 < source.length -> out.append(readEscapeChar())
                startsWith("\${") -> { advanceTo(index + 2); skipTemplateBody(); out.append(TEMPLATE) }
                source[index] == '$' && index + 1 < source.length && isIdentifierStart(source[index + 1]) -> {
                    advanceOne()
                    while (index < source.length && isIdentifierPart(source[index])) advanceOne()
                    out.append(TEMPLATE)
                }
                else -> { out.append(source[index]); advanceOne() }
            }
        }
        if (index < source.length && source[index] == '"') advanceOne()
        return out.toString()
    }

    private fun readEscapeChar(): Char {
        val next = source[index + 1]
        if (next == 'u' && index + 6 <= source.length) {
            val code = source.substring(index + 2, index + 6).toIntOrNull(16)
            if (code != null) {
                advanceTo(index + 6)
                return code.toChar()
            }
        }
        advanceTo(index + 2)
        return when (next) {
            '\\' -> '\\'
            '"' -> '"'
            '\'' -> '\''
            '$' -> '$'
            't' -> '\t'
            'b' -> '\b'
            'n' -> '\n'
            'r' -> '\r'
            else -> next
        }
    }

    private fun readRawString(): String {
        val out = StringBuilder()
        advanceTo(index + 3)
        while (index < source.length) {
            if (startsWith("\"\"\"")) {
                var end = index + 3
                while (end < source.length && source[end] == '"') end++
                repeat(end - (index + 3)) { out.append('"') }
                advanceTo(end)
                return out.toString()
            }
            when {
                startsWith("\${") -> { advanceTo(index + 2); skipTemplateBody(); out.append(TEMPLATE) }
                source[index] == '$' && index + 1 < source.length && isIdentifierStart(source[index + 1]) -> {
                    advanceOne()
                    while (index < source.length && isIdentifierPart(source[index])) advanceOne()
                    out.append(TEMPLATE)
                }
                else -> { out.append(source[index]); advanceOne() }
            }
        }
        return out.toString()
    }

    private fun skipTemplateBody() {
        var depth = 1
        while (index < source.length && depth > 0) {
            when {
                startsWith("//") -> skipLineComment()
                startsWith("/*") -> skipBlockComment()
                startsWith("\"\"\"") -> readRawString()
                source[index] == '"' -> readNormalString()
                source[index] == '\'' -> skipCharLiteral()
                source[index] == '{' -> { depth++; advanceOne() }
                source[index] == '}' -> { depth--; advanceOne() }
                else -> advanceOne()
            }
        }
    }

    private fun skipTrivia() {
        while (index < source.length) {
            when {
                source[index].isWhitespace() -> advanceOne()
                startsWith("//") -> skipLineComment()
                startsWith("/*") -> skipBlockComment()
                else -> return
            }
        }
    }

    private fun skipLineComment() {
        val end = source.indexOf('\n', index).let { if (it < 0) source.length else it }
        advanceTo(end)
    }

    private fun skipBlockComment() {
        var depth = 0
        while (index < source.length) {
            when {
                startsWith("/*") -> { depth++; advanceTo(index + 2) }
                startsWith("*/") -> { depth--; advanceTo(index + 2); if (depth == 0) return }
                else -> advanceOne()
            }
        }
    }

    private fun skipCharLiteral() {
        advanceOne()
        if (index < source.length && source[index] == '\\') {
            if (index + 1 < source.length && source[index + 1] == 'u' && index + 6 <= source.length) advanceTo(index + 6)
            else advanceTo(minOf(index + 2, source.length))
        } else if (index < source.length && source[index] != '\n') {
            advanceOne()
        }
        if (index < source.length && source[index] == '\'') advanceOne()
    }

    private inline fun attempt(read: () -> Boolean): Boolean {
        val savedIndex = index
        val savedLine = line
        if (read()) return true
        index = savedIndex
        line = savedLine
        return false
    }

    private fun skipTriviaAndMatchWord(word: String): Boolean {
        skipTrivia()
        return matchWord(word)
    }

    private fun skipTriviaAndConsume(char: Char): Boolean {
        skipTrivia()
        return consumeChar(char)
    }

    private fun consumeChar(char: Char): Boolean {
        if (index < source.length && source[index] == char) {
            advanceOne()
            return true
        }
        return false
    }

    private fun matchWord(word: String): Boolean {
        if (!startsWith(word) || !isWordBoundary(index, word.length)) return false
        advanceTo(index + word.length)
        return true
    }

    private fun isWordBoundary(start: Int, length: Int): Boolean {
        val beforeOk = start == 0 || !isIdentifierPart(source[start - 1])
        val after = start + length
        val afterOk = after >= source.length || !isIdentifierPart(source[after])
        return beforeOk && afterOk
    }

    private fun startsWith(token: String) = source.startsWith(token, index)

    private fun advanceOne() {
        if (source[index] == '\n') line++
        index++
    }

    private fun advanceTo(end: Int) {
        for (i in index until end) if (source[i] == '\n') line++
        index = end
    }

    private fun isIdentifierStart(c: Char) = c == '_' || c.isLetter()

    private fun isIdentifierPart(c: Char) = c == '_' || c.isLetterOrDigit()

    companion object {
        private const val REGEX_CONSTRUCTOR = "Regex"
        private const val REGEX_OPTION = "RegexOption"
        private const val PATTERN_CLASS = "Pattern"
        private const val COMPILE_METHOD = "compile"
        private const val TO_REGEX_METHOD = "toRegex"
        private const val PATTERN_ARGUMENT = "pattern"
        private const val LITERAL_FLAG = "LITERAL"
        private val STRING_TRANSFORMS = setOf("trimIndent", "trimMargin", "trim")

        const val TEMPLATE = '\u0000'

        fun extract(source: String): List<RegexLiteral> = KotlinRegexLiterals(source).scan()
    }
}
