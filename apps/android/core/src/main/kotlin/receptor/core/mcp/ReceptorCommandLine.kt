package receptor.core.mcp

import receptor.core.cli.ShellAnswered

sealed interface ReceptorCommandLine {
    data class Accepted(val argv: List<String>, val stdin: String?) : ReceptorCommandLine

    data class Refused(val what: String) : ReceptorCommandLine

    companion object {
        private const val PROGRAM = "receptor"
        private const val HEREDOC = "<<"
        private const val TAB_STRIPPING_HEREDOC = "<<-"
        private const val PLAIN_PUNCTUATION = "-_./:=@,+%~"
        private const val DOUBLE_QUOTE_ESCAPABLE = "\"\\"
        private const val DOUBLE_QUOTE_EXPANDING = "$`"
        private const val EMPTY = "an empty command"
        private const val OTHER_PROGRAM = "a program other than receptor"
        private const val ASSIGNMENT = "`VAR=`"
        private const val LINE_BREAK = "a line break"
        private const val UNUSUAL_BLANK = "a blank character other than a space or tab"
        private const val UNCLOSED_QUOTE = "an unclosed quote"
        private const val OTHER_HEREDOC = "a heredoc other than <<'EOF'"
        private const val SECOND_HEREDOC = "a second heredoc"
        private const val UNFINISHED_HEREDOC = "an unfinished heredoc"
        private const val AFTER_HEREDOC = "text after the heredoc"

        fun parse(line: String): ReceptorCommandLine = try {
            Scanner(line.trim(::isShellBlank)).readCommand()
        } catch (refusal: Refusal) {
            Refused(refusal.what)
        }

        fun isOneReceptorCommand(line: String): Boolean = parse(line) is Accepted

        private fun nameCharacter(c: Char): String = when {
            c == '`' -> "`` ` ``"
            c.isWhitespace() || c.isISOControl() -> UNUSUAL_BLANK
            else -> "`$c`"
        }

        private fun isShellBlank(c: Char) = c == ' ' || c == '\t' || c == '\n'
    }

    private class Refusal(val what: String) : Exception(what)

    private class Scanner(private val text: String) {
        private var at = 0

        fun readCommand(): Accepted {
            val words = mutableListOf<String>()
            var delimiter: String? = null
            while (true) {
                skipBlanks()
                if (at >= text.length) {
                    if (delimiter != null) throw Refusal(UNFINISHED_HEREDOC)
                    return Accepted(requireReceptorArguments(words), null)
                }
                if (text[at] == '\n') {
                    if (delimiter == null) throw Refusal(LINE_BREAK)
                    at++
                    return Accepted(requireReceptorArguments(words), readBody(delimiter))
                }
                if (text.startsWith(HEREDOC, at)) {
                    if (text.startsWith(TAB_STRIPPING_HEREDOC, at)) throw Refusal("`$TAB_STRIPPING_HEREDOC`")
                    if (delimiter != null) throw Refusal(SECOND_HEREDOC)
                    at += HEREDOC.length
                    skipBlanks()
                    delimiter = readDelimiter()
                    continue
                }
                words += readWord()
            }
        }

        private fun requireReceptorArguments(words: List<String>): List<String> {
            val program = words.firstOrNull() ?: throw Refusal(EMPTY)
            if (program != PROGRAM) throw Refusal(if ('=' in program) ASSIGNMENT else OTHER_PROGRAM)
            if (words.getOrNull(1) == ShellAnswered.JOB_GROUP) throw Refusal(NoShell.JOB)
            return words.drop(1)
        }

        private fun readBody(delimiter: String): String {
            val lines = text.substring(at).split('\n')
            val end = lines.indexOf(delimiter)
            if (end < 0) throw Refusal(UNFINISHED_HEREDOC)
            if (lines.drop(end + 1).any { left -> !left.all(::isShellBlank) }) throw Refusal(AFTER_HEREDOC)
            return lines.take(end).joinToString("") { "$it\n" }
        }

        private fun readDelimiter(): String {
            val quote = text.getOrNull(at)?.takeIf { it == '\'' || it == '"' } ?: throw Refusal(OTHER_HEREDOC)
            val close = text.indexOf(quote, at + 1)
            if (close < 0) throw Refusal(UNCLOSED_QUOTE)
            val tag = text.substring(at + 1, close)
            at = close + 1
            if (tag.isEmpty() || !tag.all(::isPlain)) throw Refusal(OTHER_HEREDOC)
            if (at < text.length && !isBlank(text[at]) && text[at] != '\n') throw Refusal(OTHER_HEREDOC)
            return tag
        }

        private fun readWord(): String {
            val word = StringBuilder()
            while (at < text.length && !isBlank(text[at]) && text[at] != '\n') {
                when (val c = text[at]) {
                    '\'' -> word.append(readSingleQuoted())
                    '"' -> word.append(readDoubleQuoted())
                    else -> if (isPlain(c)) { word.append(c); at++ } else throw Refusal(nameCharacter(c))
                }
            }
            return word.toString()
        }

        private fun readSingleQuoted(): String {
            val close = text.indexOf('\'', at + 1)
            if (close < 0) throw Refusal(UNCLOSED_QUOTE)
            return text.substring(at + 1, close).also { at = close + 1 }
        }

        private fun readDoubleQuoted(): String {
            val word = StringBuilder()
            at++
            while (at < text.length) {
                val c = text[at]
                when {
                    c == '"' -> { at++; return word.toString() }
                    c in DOUBLE_QUOTE_EXPANDING -> throw Refusal(nameCharacter(c))
                    c == '\\' -> {
                        val escaped = text.getOrNull(at + 1)?.takeIf { it in DOUBLE_QUOTE_ESCAPABLE } ?: throw Refusal(nameCharacter(c))
                        word.append(escaped)
                        at += 2
                    }
                    else -> { word.append(c); at++ }
                }
            }
            throw Refusal(UNCLOSED_QUOTE)
        }

        private fun skipBlanks() {
            while (at < text.length && isBlank(text[at])) at++
        }

        private fun isBlank(c: Char) = c == ' ' || c == '\t'

        private fun isPlain(c: Char) = c.isLetterOrDigit() || c in PLAIN_PUNCTUATION
    }
}
