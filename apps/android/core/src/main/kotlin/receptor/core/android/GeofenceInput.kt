package receptor.core.android

import receptor.core.events.EventKind

sealed interface GeofenceInput {
    data object Ignore : GeofenceInput
    class Crossing(val name: String, val direction: Direction) : GeofenceInput

    enum class Direction(val event: EventKind) {
        ENTER(EventKind.GEOFENCE_ENTER), EXIT(EventKind.GEOFENCE_EXIT)
    }

    companion object {

        fun parse(name: String?, readEntering: () -> Boolean): GeofenceInput {
            if (name == null) return Ignore
            return Crossing(name, if (readEntering()) Direction.ENTER else Direction.EXIT)
        }
    }
}
