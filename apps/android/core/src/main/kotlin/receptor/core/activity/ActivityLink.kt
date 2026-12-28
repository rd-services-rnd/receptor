package receptor.core.activity

import receptor.core.files.LinkKind

enum class LinkEndCause(val stored: String) {
    USED("used"),
    OWNER("owner"),
    AGENT("agent"),
    ACCESS("access"),
    ;

    companion object {
        fun find(stored: String?): LinkEndCause? = entries.firstOrNull { it.stored == stored }
    }
}

data class LinkEnd(val cause: LinkEndCause, val atMs: Long)

data class ActivityLink(
    val id: String,
    val connectionId: String,
    val kind: LinkKind,
    val expiresAtMs: Long,
    val isOnce: Boolean,
    val device: String?,
    val end: LinkEnd?,
)

sealed interface ActivityLinkState {
    data object Working : ActivityLinkState
    data object Expired : ActivityLinkState
    data class Ended(val end: LinkEnd) : ActivityLinkState

    companion object {
        fun find(link: ActivityLink, nowMs: Long): ActivityLinkState = when {
            link.end != null -> Ended(link.end)
            link.expiresAtMs < nowMs -> Expired
            else -> Working
        }
    }
}
