package receptor.core.modules.places

import kotlinx.serialization.Serializable

sealed interface PlacesEvent {
    @Serializable
    data class Crossing(val id: Int, val entering: Boolean) : PlacesEvent {
        init { require(id > 0) }
    }

    @Serializable
    data class Fix(
        val lat: Double,
        val lon: Double,
        val timeMs: Long,
        val provider: String?,
        val accuracyM: Float?,
        val altitudeM: Double?,
        val speedMps: Float?,
        val bearing: Float?,
    ) : PlacesEvent {
        init {
            require(lat in -90.0..90.0 && lon in -180.0..180.0 && timeMs >= 0)
            require(accuracyM == null || accuracyM.isFinite() && accuracyM >= 0)
            require(altitudeM == null || altitudeM.isFinite())
            require(speedMps == null || speedMps.isFinite() && speedMps >= 0)
            require(bearing == null || bearing >= 0 && bearing < 360)
        }
    }
}

@Serializable
data class PlacesUpdate(val crossing: PlacesEvent.Crossing?, val fix: PlacesEvent.Fix?) {
    init { require((crossing == null) != (fix == null)) }

    val event: PlacesEvent get() = crossing ?: checkNotNull(fix)
}
