package receptor.core.android

import receptor.core.events.EventKind

sealed interface SystemBroadcastInput {
    data object Ignore : SystemBroadcastInput
    class Event(val kind: Kind) : SystemBroadcastInput

    enum class Source { SYSTEM, BLUETOOTH }

    enum class Kind(val action: String, val event: EventKind, val source: Source = Source.SYSTEM) {
        POWER_CONNECTED("android.intent.action.ACTION_POWER_CONNECTED", EventKind.POWER_CONNECTED),
        POWER_DISCONNECTED("android.intent.action.ACTION_POWER_DISCONNECTED", EventKind.POWER_DISCONNECTED),
        BATTERY_LOW("android.intent.action.BATTERY_LOW", EventKind.BATTERY_LOW),
        BATTERY_OKAY("android.intent.action.BATTERY_OKAY", EventKind.BATTERY_OKAY),
        SCREEN_ON("android.intent.action.SCREEN_ON", EventKind.SCREEN_ON),
        SCREEN_OFF("android.intent.action.SCREEN_OFF", EventKind.SCREEN_OFF),
        UNLOCKED("android.intent.action.USER_PRESENT", EventKind.UNLOCKED),
        BLUETOOTH_CONNECTED("android.bluetooth.device.action.ACL_CONNECTED", EventKind.BLUETOOTH_CONNECTED, Source.BLUETOOTH),
        BLUETOOTH_DISCONNECTED("android.bluetooth.device.action.ACL_DISCONNECTED", EventKind.BLUETOOTH_DISCONNECTED, Source.BLUETOOTH),
    }

    companion object {
        fun parse(action: String?): SystemBroadcastInput = Kind.entries.firstOrNull { it.action == action }?.let(::Event) ?: Ignore
    }
}
