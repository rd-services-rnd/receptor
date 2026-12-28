package receptor.core.screen

class ReadableNodes(private val pkg: String?, private val hidden: HiddenNotificationText) {
    val isUnreadable: Boolean get() = hidden.isUnreadableIn(pkg)

    fun isReadable(text: String?, description: String?): Boolean =
        !hidden.isMentionedIn(pkg, text) && !hidden.isMentionedIn(pkg, description)

    fun toReadableText(text: String?): String? = text?.takeUnless { hidden.isMentionedIn(pkg, it) }
}
