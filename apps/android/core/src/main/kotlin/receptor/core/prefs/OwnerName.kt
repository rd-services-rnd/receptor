package receptor.core.prefs

object OwnerName {
    const val DEFAULT = "the owner"

    enum class Source(private val isMissing: (String) -> Boolean) {
        OWNER_SETTINGS(String::isBlank),
        SHELL_SETTINGS({ false }),
        COPIED_CONFIG(String::isEmpty);

        fun parse(value: String?): String = value?.takeUnless(isMissing) ?: DEFAULT
    }
}
