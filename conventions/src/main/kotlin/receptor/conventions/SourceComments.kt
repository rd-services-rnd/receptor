package receptor.conventions

object SourceComments {
    fun parse(path: String, text: String): List<Comment> = when {
        path.endsWith(".kt") || path.endsWith(".kts") -> KotlinComments.parse(text)
        path.endsWith(".go") -> CStyleComments.parse(text, CStyleComments.Language.GO)
        path.endsWith(".ts") -> CStyleComments.parse(text, CStyleComments.Language.TYPESCRIPT)
        path.endsWith(".sh") -> ShellComments.parse(text)
        path.endsWith(".yml") || path.endsWith(".pro") -> HashLineComments.parse(text)
        path.endsWith(".xml") -> XmlComments.parse(text)
        else -> throw IllegalArgumentException("No comment lexer for $path")
    }
}
