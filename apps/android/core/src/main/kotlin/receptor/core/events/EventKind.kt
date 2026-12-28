package receptor.core.events

import receptor.core.abilities.AbilityId
import receptor.core.features.Feature

enum class EventKind(val type: String, val needs: String, val ability: AbilityId?, val feature: Feature? = null) {
    NOTIFICATION_POSTED("notification.posted", "notification access", AbilityId.NOTIFICATIONS),
    NOTIFICATION_REMOVED("notification.removed", "notification access", AbilityId.NOTIFICATIONS),
    SMS_RECEIVED("sms.received", "receive text messages", AbilityId.MESSAGES, Feature.TEXT_MESSAGES),
    CALL_STATE("call.state", "phone state", AbilityId.MESSAGES),
    POWER_CONNECTED("power.connected", "always", null),
    POWER_DISCONNECTED("power.disconnected", "always", null),
    BATTERY_LOW("battery.low", "always", null),
    BATTERY_OKAY("battery.okay", "always", null),
    SCREEN_ON("screen.on", "always", null),
    SCREEN_OFF("screen.off", "always", null),
    UNLOCKED("unlocked", "always", null),
    NETWORK_CONNECTED("network.connected", "always", null),
    NETWORK_LOST("network.lost", "always", null),
    BLUETOOTH_CONNECTED("bluetooth.connected", "nearby devices", null),
    BLUETOOTH_DISCONNECTED("bluetooth.disconnected", "nearby devices", null),
    APP_FOREGROUND("app.foreground", "accessibility", AbilityId.SCREEN, Feature.SCREEN_CONTROL),
    GEOFENCE_ENTER("geofence.enter", "location all the time", AbilityId.LOCATION, Feature.PLACES),
    GEOFENCE_EXIT("geofence.exit", "location all the time", AbilityId.LOCATION, Feature.PLACES),
    LOCATION("location", "location all the time (with 'receptor loc track')", AbilityId.LOCATION, Feature.PLACES),
    BOOT("boot", "always", null),
    ;

    fun isReadableWith(abilitiesOn: Set<AbilityId>): Boolean = ability == null || ability in abilitiesOn

    fun isRecordable(isAbilityOn: (AbilityId) -> Boolean): Boolean = ability?.let(isAbilityOn) ?: true

    companion object {
        fun find(type: String): EventKind? = entries.firstOrNull { it.type == type }

        fun isReadableWith(type: String, abilitiesOn: Set<AbilityId>): Boolean = find(type)?.isReadableWith(abilitiesOn) == true

        fun listLeftOut(pattern: String?, abilitiesOn: Set<AbilityId>, kinds: List<EventKind> = entries): List<AbilityId> =
            kinds.filter { pattern == null || EventFilter.typeMatches(pattern, it.type) }
                .mapNotNull { it.ability }.filterNot { it in abilitiesOn }.distinct().sorted()

        fun findOwningAbility(pattern: String): AbilityId? =
            entries.filter { EventFilter.typeMatches(pattern, it.type) }.map { it.ability }.toSet().singleOrNull()
    }
}
