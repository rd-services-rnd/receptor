package receptor.core.screen

import receptor.core.apps.SystemPackages

sealed interface HiddenNotificationText {
    fun isUnreadableIn(pkg: String?): Boolean
    fun isShownIn(pkg: String?, text: String?): Boolean
    fun isMentionedIn(pkg: String?, text: String?): Boolean

    data object Unknown : HiddenNotificationText {
        override fun isUnreadableIn(pkg: String?) = pkg == SystemPackages.SYSTEM_UI
        override fun isShownIn(pkg: String?, text: String?) = false
        override fun isMentionedIn(pkg: String?, text: String?) = false
    }

    class Known(texts: Collection<String>) : HiddenNotificationText {
        private val texts = texts.map(String::trim).filter(String::isNotEmpty).toSet()

        override fun isUnreadableIn(pkg: String?) = false
        override fun isShownIn(pkg: String?, text: String?) = pkg == SystemPackages.SYSTEM_UI && text != null && text.trim() in texts
        override fun isMentionedIn(pkg: String?, text: String?) =
            pkg == SystemPackages.SYSTEM_UI && !text.isNullOrBlank() && texts.any { text.contains(it) }
    }
}
