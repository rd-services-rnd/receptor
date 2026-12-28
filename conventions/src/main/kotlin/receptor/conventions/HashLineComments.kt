package receptor.conventions

object HashLineComments {
    private const val QUOTE_OPENS_AFTER = " \t:[{,-"

    fun parse(source: String): List<Comment> = source.lines().mapIndexedNotNull { i, text ->
        commentStart(text)?.let { start -> Comment(Comment.Kind.HASH, i + 1, i + 1, text.substring(start)) }
    }

    private fun commentStart(text: String): Int? {
        var quote: Char? = null
        for ((i, c) in text.withIndex()) {
            val open = quote
            when {
                open != null -> if (c == open) quote = null
                (c == '"' || c == '\'') && (i == 0 || text[i - 1] in QUOTE_OPENS_AFTER) -> quote = c
                c == '#' && (i == 0 || text[i - 1].isWhitespace()) -> return i
            }
        }
        return null
    }
}
