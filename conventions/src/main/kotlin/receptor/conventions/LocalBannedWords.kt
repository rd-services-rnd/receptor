package receptor.conventions

import java.io.File

class LocalBannedWords(private val patterns: List<Regex>) : BannedRule {
    override val why = "Names a person, machine or network on the local banned words list. Keep personal details out of the code."

    override fun matches(comment: Comment): Boolean = patterns.any { it.containsMatchIn(comment.body) }

    fun listMatchingLines(text: String): List<Int> =
        text.lines().withIndex().filter { (_, line) -> patterns.any { it.containsMatchIn(line) } }.map { it.index + 1 }

    override fun toString() = "LOCAL_WORDS"

    companion object {
        const val FILE_NAME = "local-banned-words.txt"
        const val PATH = "conventions/$FILE_NAME"

        fun parse(text: String) = LocalBannedWords(
            text.lines().map(String::trim).filter(String::isNotEmpty).map { Regex(it, RegexOption.IGNORE_CASE) },
        )

        fun read(root: File): LocalBannedWords {
            val file = root.resolve(PATH)
            if (!file.isFile) return LocalBannedWords(emptyList())
            return parse(file.readText())
        }
    }
}
