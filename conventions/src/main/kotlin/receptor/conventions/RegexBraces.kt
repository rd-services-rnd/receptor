package receptor.conventions

data class RegexBraceViolation(val path: String, val line: Int, val brace: Char, val pattern: String) {
    fun format(): String = "$path:$line unescaped '$brace' in regex literal: ${pattern.replace(KotlinRegexLiterals.TEMPLATE.toString(), "\${...}")}"
}

object RegexBraces {
    private val BRACED_ESCAPES = setOf('p', 'P', 'x', 'N')

    fun listViolations(files: List<SourceFile>): List<RegexBraceViolation> =
        files.flatMap(::listViolationsInFile)

    fun listViolationsInFile(file: SourceFile): List<RegexBraceViolation> =
        KotlinRegexLiterals.extract(file.text).flatMap { literal ->
            listUnescapedBraces(literal.pattern).map { brace ->
                RegexBraceViolation(file.path, literal.line, brace, literal.pattern)
            }
        }

    fun listUnescapedBraces(pattern: String): List<Char> {
        val bad = mutableListOf<Char>()
        var i = 0
        var charClassDepth = 0
        while (i < pattern.length) {
            val c = pattern[i]
            when {
                c == '\\' -> i = skipEscape(pattern, i, charClassDepth)
                charClassDepth > 0 -> when (c) {
                    '[' -> {
                        charClassDepth++
                        i = enterCharClass(pattern, i)
                    }
                    ']' -> {
                        charClassDepth--
                        i++
                    }
                    else -> i++
                }
                c == '[' -> {
                    charClassDepth = 1
                    i = enterCharClass(pattern, i)
                }
                c == '{' -> {
                    val end = matchQuantifierEnd(pattern, i)
                    if (end != null) {
                        i = end
                    } else {
                        bad += '{'
                        i++
                    }
                }
                c == '}' -> {
                    bad += '}'
                    i++
                }
                else -> i++
            }
        }
        return bad
    }

    private fun enterCharClass(pattern: String, openBracket: Int): Int {
        var i = openBracket + 1
        if (i < pattern.length && pattern[i] == '^') i++
        if (i < pattern.length && pattern[i] == ']') i++
        return i
    }

    private fun skipEscape(pattern: String, backslash: Int, charClassDepth: Int): Int {
        if (backslash + 1 >= pattern.length) return pattern.length
        val next = pattern[backslash + 1]
        if (next == 'Q') {
            val end = pattern.indexOf("\\E", backslash + 2)
            return if (end < 0) pattern.length else end + 2
        }
        if (charClassDepth == 0 && next in BRACED_ESCAPES && backslash + 2 < pattern.length && pattern[backslash + 2] == '{') {
            val end = matchBracedEscapeEnd(pattern, backslash + 2, next == 'x')
            if (end != null) return end
        }
        return backslash + 2
    }

    private fun matchBracedEscapeEnd(pattern: String, openBrace: Int, hexOnly: Boolean): Int? {
        var i = openBrace + 1
        if (i >= pattern.length || pattern[i] == '}') return null
        while (i < pattern.length && pattern[i] != '}') {
            val c = pattern[i]
            if (c == '{' || c == '\\') return null
            if (hexOnly && c != KotlinRegexLiterals.TEMPLATE && c !in '0'..'9' && c !in 'a'..'f' && c !in 'A'..'F') return null
            i++
        }
        return if (i < pattern.length && pattern[i] == '}') i + 1 else null
    }

    private fun matchQuantifierEnd(pattern: String, openBrace: Int): Int? {
        val afterFirst = readQuantifierNumber(pattern, openBrace + 1) ?: return null
        if (afterFirst >= pattern.length) return null
        if (pattern[afterFirst] == '}') return afterFirst + 1
        if (pattern[afterFirst] != ',') return null
        val afterComma = afterFirst + 1
        if (afterComma < pattern.length && pattern[afterComma] == '}') return afterComma + 1
        val afterSecond = readQuantifierNumber(pattern, afterComma) ?: return null
        return if (afterSecond < pattern.length && pattern[afterSecond] == '}') afterSecond + 1 else null
    }

    private fun readQuantifierNumber(pattern: String, start: Int): Int? {
        var i = start
        while (i < pattern.length && (pattern[i] in '0'..'9' || pattern[i] == KotlinRegexLiterals.TEMPLATE)) i++
        return if (i > start) i else null
    }
}
