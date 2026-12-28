package receptor.conventions

class ShellComments private constructor(private val source: String) {
    private var index = 0
    private var line = 1
    private val found = mutableListOf<Comment>()
    private val pendingHeredocs = mutableListOf<String>()
    private var arithmeticDepth = 0

    private fun advanceTo(end: Int) {
        val stop = minOf(end, source.length)
        for (i in index until stop) if (source[i] == '\n') line++
        index = stop
    }

    private fun scan(): List<Comment> {
        while (index < source.length) {
            val c = source[index]
            when {
                c == '#' && isWordStart() -> readComment()
                c == '\\' -> advanceTo(index + 2)
                source.startsWith("$'", index) -> advanceTo(endOfAnsiCQuoted(index + 1))
                c == '\'' -> advanceTo(source.indexOf('\'', index + 1).let { if (it < 0) source.length else it + 1 })
                c == '"' -> advanceTo(endOfDoubleQuoted(index))
                source.startsWith("((", index) -> { arithmeticDepth++; advanceTo(index + 2) }
                source.startsWith("))", index) && arithmeticDepth > 0 -> { arithmeticDepth--; advanceTo(index + 2) }
                arithmeticDepth == 0 && source.startsWith("<<", index) && !source.startsWith("<<<", index) -> readHeredocMarker()
                c == '\n' -> { advanceTo(index + 1); skipPendingHeredocs() }
                else -> advanceTo(index + 1)
            }
        }
        return found
    }

    private fun isWordStart(): Boolean = index == 0 || source[index - 1].isWhitespace() || source[index - 1] in ";&|()"

    private fun readComment() {
        val end = source.indexOf('\n', index).let { if (it < 0) source.length else it }
        found += Comment(Comment.Kind.HASH, line, line, source.substring(index, end))
        advanceTo(end)
    }

    private fun endOfDoubleQuoted(from: Int): Int {
        var i = from + 1
        while (i < source.length && source[i] != '"') {
            i = when {
                source[i] == '\\' -> i + 2
                source.startsWith("$(", i) -> endOfCommandSubstitution(i + 2)
                else -> i + 1
            }
        }
        return minOf(i + 1, source.length)
    }

    private fun endOfCommandSubstitution(from: Int): Int {
        var depth = 1
        var i = from
        while (i < source.length && depth > 0) {
            when (source[i]) {
                '\\' -> i += 2
                '\'' -> i = source.indexOf('\'', i + 1).let { if (it < 0) source.length else it + 1 }
                '"' -> i = endOfDoubleQuoted(i)
                '(' -> { depth++; i++ }
                ')' -> { depth--; i++ }
                else -> i++
            }
        }
        return i
    }

    private fun endOfAnsiCQuoted(from: Int): Int {
        var i = from + 1
        while (i < source.length && source[i] != '\'') i += if (source[i] == '\\') 2 else 1
        return minOf(i + 1, source.length)
    }

    private fun readHeredocMarker() {
        val match = HEREDOC.find(source, index)?.takeIf { it.range.first == index }
        if (match == null) { advanceTo(index + 2); return }
        pendingHeredocs += match.groupValues[2]
        advanceTo(match.range.last + 1)
    }

    private fun skipPendingHeredocs() {
        for (word in pendingHeredocs) {
            while (index < source.length) {
                val end = source.indexOf('\n', index).let { if (it < 0) source.length else it }
                val body = source.substring(index, end)
                advanceTo(end + 1)
                if (body.trim() == word) break
            }
        }
        pendingHeredocs.clear()
    }

    companion object {
        private val HEREDOC = Regex("""<<-?\s*\\?(['"]?)([A-Za-z_]\w*)\1""")

        fun parse(source: String): List<Comment> = ShellComments(source).scan()
    }
}
