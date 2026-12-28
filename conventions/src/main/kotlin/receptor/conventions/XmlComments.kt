package receptor.conventions

object XmlComments {
    private val COMMENT = Regex("""<!--(.*?)-->""", RegexOption.DOT_MATCHES_ALL)

    fun parse(source: String): List<Comment> = COMMENT.findAll(source).map { match ->
        val first = 1 + source.substring(0, match.range.first).count { it == '\n' }
        Comment(Comment.Kind.XML, first, first + match.value.count { it == '\n' }, match.value)
    }.toList()
}
