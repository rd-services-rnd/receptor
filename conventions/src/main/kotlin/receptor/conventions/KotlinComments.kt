package receptor.conventions

class KotlinComments private constructor(private val source: String) {
    private var index = 0
    private var line = 1
    private val found = mutableListOf<Comment>()
    private val nonCode = mutableListOf<IntRange>()

    private fun startsWith(token: String) = source.startsWith(token, index)

    private fun advanceTo(end: Int) {
        for (i in index until end) if (source[i] == '\n') line++
        index = end
    }

    private fun scan(): List<Comment> {
        while (index < source.length) {
            val start = index
            when {
                startsWith("//") -> readLineComment()
                startsWith("/*") -> readBlockComment()
                startsWith("\"\"\"") -> skipRawString()
                startsWith("\"") -> skipString()
                startsWith("'") -> skipCharLiteral()
                else -> { advanceTo(index + 1); continue }
            }
            nonCode += start until index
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
        val start = index
        var depth = 0
        var i = index
        while (i < source.length) {
            when {
                source.startsWith("/*", i) -> { depth++; i += 2 }
                source.startsWith("*/", i) -> { depth--; i += 2; if (depth == 0) break }
                else -> i++
            }
        }
        val text = source.substring(start, i)
        val kind = if (text.startsWith("/**") && text != "/**/") Comment.Kind.KDOC else Comment.Kind.BLOCK
        advanceTo(i)
        found += Comment(kind, first, line, text)
    }

    private fun skipRawString() {
        var i = index + 3
        while (i < source.length && !source.startsWith("\"\"\"", i)) {
            i = if (source.startsWith("\${", i)) skipTemplate(i + 2) else i + 1
        }
        i += 3
        while (i < source.length && source[i] == '"') i++
        advanceTo(minOf(i, source.length))
    }

    private fun skipString() {
        var i = index + 1
        while (i < source.length && source[i] != '"' && source[i] != '\n') {
            i = when {
                source[i] == '\\' -> i + 2
                source.startsWith("\${", i) -> skipTemplate(i + 2)
                else -> i + 1
            }
        }
        advanceTo(if (i < source.length && source[i] == '"') i + 1 else minOf(i, source.length))
    }

    private fun skipTemplate(from: Int): Int {
        var depth = 1
        var i = from
        while (i < source.length && depth > 0) {
            when {
                source.startsWith("\"\"\"", i) -> i = endOfRawString(i)
                source[i] == '"' -> i = endOfString(i)
                source[i] == '\'' -> i = endOfCharLiteral(i)
                source[i] == '{' -> { depth++; i++ }
                source[i] == '}' -> { depth--; i++ }
                else -> i++
            }
        }
        return i
    }

    private fun endOfString(from: Int): Int {
        var i = from + 1
        while (i < source.length && source[i] != '"' && source[i] != '\n') {
            i = when {
                source[i] == '\\' -> i + 2
                source.startsWith("\${", i) -> skipTemplate(i + 2)
                else -> i + 1
            }
        }
        return if (i < source.length && source[i] == '"') i + 1 else i
    }

    private fun endOfRawString(from: Int): Int {
        var i = from + 3
        while (i < source.length && !source.startsWith("\"\"\"", i)) {
            i = if (source.startsWith("\${", i)) skipTemplate(i + 2) else i + 1
        }
        return i + 3
    }

    private fun skipCharLiteral() = advanceTo(endOfCharLiteral(index))

    private fun endOfCharLiteral(from: Int): Int {
        val match = CHAR_LITERAL.find(source, from)?.takeIf { it.range.first == from }
        return if (match != null) from + match.value.length else from + 1
    }

    companion object {
        private val CHAR_LITERAL = Regex("""'(\\u[0-9a-fA-F]{4}|\\.|[^'\\\n])'""")

        fun parse(source: String): List<Comment> = KotlinComments(source).scan()

        fun codeOnly(source: String): String {
            val lexer = KotlinComments(source).also { it.scan() }
            val chars = source.toCharArray()
            lexer.nonCode.forEach { range -> range.forEach { if (chars[it] != '\n') chars[it] = ' ' } }
            return String(chars)
        }
    }
}
