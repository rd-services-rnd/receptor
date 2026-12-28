package receptor.core.files

sealed interface LinkKind {
    val stored: String

    enum class Known(override val stored: String) : LinkKind {
        SHARE("share"),
        UPLOAD("upload"),
    }

    data class Unknown(override val stored: String) : LinkKind

    companion object {
        fun parse(stored: String): LinkKind = Known.entries.firstOrNull { it.stored == stored } ?: Unknown(stored)
    }
}
