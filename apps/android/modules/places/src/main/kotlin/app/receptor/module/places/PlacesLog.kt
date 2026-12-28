package app.receptor.module.places

import android.util.Log

internal object PlacesLog {
    fun recordFailure(event: String) {
        Log.w("ReceptorPlaces", event)
    }
}
