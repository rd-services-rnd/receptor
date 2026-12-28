package receptor.core.abilities

import kotlinx.serialization.Serializable

@Serializable
enum class AbilityId(val key: String) {
    NOTIFICATIONS("notifications"),
    SCREEN("screen"),
    HEALTH("health"),
    LOCATION("location"),
    MESSAGES("messages"),
    CONTACTS("contacts"),
    FILES("files"),
    USAGE("usage"),
    SENSORS("sensors"),
    AGENT_NOTIFICATIONS("agent_notifications"),
    CAMERA("camera"),
    PLAYBACK("playback"),
    ;

    val needsAgentOptIn: Boolean get() = this == AGENT_NOTIFICATIONS || this == CAMERA
    val canActUnasked: Boolean get() = this == PLAYBACK

    companion object {
        fun find(key: String?): AbilityId? = entries.firstOrNull { it.key == key }
    }
}
