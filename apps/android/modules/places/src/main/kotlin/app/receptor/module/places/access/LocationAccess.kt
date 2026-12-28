package app.receptor.module.places.access

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager

internal enum class LocationNeed(val permissions: List<String> = emptyList()) {
    LOCATION(LocationAccess.WHILE_IN_USE),
    PRECISE(LocationAccess.WHILE_IN_USE),
    ALL_THE_TIME(listOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION)),
    PHONE_LOCATION,
    NOTHING,
}

internal data class LocationAccess(val hasAny: Boolean, val hasPrecise: Boolean, val hasAllTheTime: Boolean, val isPhoneLocationOn: Boolean) {
    fun toNeed(): LocationNeed = when {
        !hasAny -> LocationNeed.LOCATION
        !hasPrecise -> LocationNeed.PRECISE
        !hasAllTheTime -> LocationNeed.ALL_THE_TIME
        !isPhoneLocationOn -> LocationNeed.PHONE_LOCATION
        else -> LocationNeed.NOTHING
    }

    companion object {
        val WHILE_IN_USE = listOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)

        fun get(context: Context): LocationAccess {
            fun isHeld(permission: String) = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
            return LocationAccess(
                hasAny = WHILE_IN_USE.any(::isHeld),
                hasPrecise = isHeld(Manifest.permission.ACCESS_FINE_LOCATION),
                hasAllTheTime = isHeld(Manifest.permission.ACCESS_BACKGROUND_LOCATION),
                isPhoneLocationOn = context.getSystemService(LocationManager::class.java).isLocationEnabled,
            )
        }
    }
}
