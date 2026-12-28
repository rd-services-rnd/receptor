package app.receptor.module.places

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.location.LocationRequest
import android.os.IBinder
import android.os.SystemClock
import app.receptor.module.RemoteModuleCallback
import receptor.core.catchAndRecordFailure
import receptor.core.modules.places.PlacesCall
import receptor.core.modules.places.PlacesEvent
import receptor.core.modules.places.PlacesRequest
import receptor.core.modules.places.PlacesUpdate
import java.util.UUID

internal object PlacesWatch {
    private const val TRACKING = 0
    private const val MIN_DISTANCE_M = 25f
    private const val NO_EXPIRY = -1L
    private const val REGISTRATION = "registration"
    private const val FENCE_ID = "fence_id"
    private var current: Registration? = null

    @Synchronized
    fun replace(context: Context, args: PlacesRequest, binder: IBinder?, deadlineMs: Long) {
        stop()
        if (binder == null) return
        val registration = Registration(context, binder)
        current = registration
        var ready = false
        try {
            registration.start(args, deadlineMs)
            ready = true
        } finally {
            if (!ready) stop()
        }
    }

    @Synchronized
    fun deliver(intent: Intent) {
        val registration = current ?: return
        if (!registration.deliver(intent)) stop()
    }

    @Synchronized
    fun stop() {
        val registration = current ?: return
        current = null
        registration.close()
    }

    @Synchronized
    private fun onDeath(registration: Registration) {
        if (registration === current) stop()
    }

    private class Registration(private val context: Context, binder: IBinder) {
        private val manager = checkNotNull(context.getSystemService(LocationManager::class.java))
        private val callback = RemoteModuleCallback(binder, PlacesCall.callback, PlacesLog::recordFailure) { onDeath(this) }
        private val registration = PlacesRegistration(UUID.randomUUID().toString(), SystemClock.elapsedRealtimeNanos())
        private val intents = mutableMapOf<Int, PendingIntent>()

        private fun hasAccess() =
            context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED &&
                context.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED

        fun start(args: PlacesRequest, deadlineMs: Long) {
            if (!hasAccess()) throw SecurityException()
            callback.linkToDeath()
            for (fence in args.fences) {
                check(SystemClock.elapsedRealtime() < deadlineMs)
                manager.addProximityAlert(fence.lat, fence.lon, fence.radiusM.toFloat(), NO_EXPIRY, createIntent(fence.id))
            }
            args.everyMs?.let { intervalMs ->
                val provider = if (manager.hasProvider(LocationManager.FUSED_PROVIDER)) LocationManager.FUSED_PROVIDER else LocationManager.NETWORK_PROVIDER
                val request = LocationRequest.Builder(intervalMs)
                    .setQuality(LocationRequest.QUALITY_BALANCED_POWER_ACCURACY)
                    .setMinUpdateDistanceMeters(MIN_DISTANCE_M).build()
                manager.requestLocationUpdates(provider, request, createIntent(TRACKING))
            }
            check(SystemClock.elapsedRealtime() < deadlineMs)
        }

        private fun createIntent(id: Int): PendingIntent {
            val intent = Intent(context, PlacesReceiver::class.java).putExtra(REGISTRATION, registration.token).putExtra(FENCE_ID, id)
            return PendingIntent.getBroadcast(context, id, intent, PendingIntent.FLAG_CANCEL_CURRENT or PendingIntent.FLAG_MUTABLE)
                .also { intents[id] = it }
        }

        fun deliver(intent: Intent): Boolean {
            if (!hasAccess()) return false
            val id = intent.getIntExtra(FENCE_ID, -1)
            if (!registration.accepts(intent.getStringExtra(REGISTRATION), id, intents.keys)) return true
            if (id != TRACKING) {
                val entering = intent.extras?.get(LocationManager.KEY_PROXIMITY_ENTERING) as? Boolean ?: return true
                return callback.send(PlacesUpdate(PlacesEvent.Crossing(id, entering), null))
            }
            val location = intent.getParcelableExtra(LocationManager.KEY_LOCATION_CHANGED, Location::class.java) ?: return true
            if (!registration.acceptsFix(location.elapsedRealtimeNanos)) return true
            return callback.send(PlacesUpdate(null, location.toFix()))
        }

        private fun Location.toFix() = PlacesEvent.Fix(
            latitude, longitude, time, provider, accuracy.takeIf { hasAccuracy() }, altitude.takeIf { hasAltitude() },
            speed.takeIf { hasSpeed() }, bearing.takeIf { hasBearing() },
        )

        fun close() {
            callback.close()
            for ((id, intent) in intents) {
                PlacesLog::recordFailure.catchAndRecordFailure("Places removal failed") {
                    try {
                        if (id == TRACKING) manager.removeUpdates(intent) else manager.removeProximityAlert(intent)
                    } finally {
                        intent.cancel()
                    }
                }
            }
        }
    }
}
