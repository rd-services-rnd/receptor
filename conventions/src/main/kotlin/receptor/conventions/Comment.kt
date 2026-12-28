package receptor.conventions

data class Comment(val kind: Kind, val firstLine: Int, val lastLine: Int, val text: String) {
    enum class Kind { LINE, BLOCK, KDOC, HASH, XML }

    val body: String
        get() = when (kind) {
            Kind.LINE -> text.removePrefix("//")
            Kind.HASH -> text.removePrefix("#")
            Kind.XML -> text.removePrefix("<!--").removeSuffix("-->").lines().joinToString("\n") { it.trim() }
            Kind.BLOCK, Kind.KDOC -> text.removePrefix("/**").removePrefix("/*").removeSuffix("*/")
                .lines().joinToString("\n") { it.trim().removePrefix("*").trim() }
        }.trim()
}
