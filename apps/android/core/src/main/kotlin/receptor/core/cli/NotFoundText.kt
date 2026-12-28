package receptor.core.cli

object NotFoundText {
    private const val MISSING_PATH_PREFIX = "No file or folder at "
    private val OWNER_READABLE_PREFIXES = listOf("Nothing in ", "No field in ", MISSING_PATH_PREFIX)

    fun buildMissingPath(path: String): String = "$MISSING_PATH_PREFIX$path."

    fun findOwnerSentence(message: String?): String? =
        message?.takeIf { text -> OWNER_READABLE_PREFIXES.any(text::startsWith) }?.removeSuffix(".")
}
