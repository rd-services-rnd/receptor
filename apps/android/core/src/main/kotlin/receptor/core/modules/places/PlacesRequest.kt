package receptor.core.modules.places

import kotlinx.serialization.Serializable
import receptor.core.prefs.StoredTracking

@Serializable
data class PlacesFence(val id: Int, val lat: Double, val lon: Double, val radiusM: Double) {
    init {
        require(id > 0 && lat in -90.0..90.0 && lon in -180.0..180.0)
        require(radiusM > 0 && radiusM.toFloat().isFinite() && radiusM.toFloat() > 0)
    }
}

@Serializable
data class PlacesRequest(val fences: List<PlacesFence>, val everyMs: Long?) {
    init {
        require(fences.map { it.id }.distinct().size == fences.size)
        require(everyMs == null || everyMs >= StoredTracking.MIN_INTERVAL_MS)
    }

    val isWatching: Boolean get() = fences.isNotEmpty() || everyMs != null

    fun accepts(event: PlacesEvent): Boolean = when (event) {
        is PlacesEvent.Crossing -> fences.any { it.id == event.id }
        is PlacesEvent.Fix -> everyMs != null
    }
}
