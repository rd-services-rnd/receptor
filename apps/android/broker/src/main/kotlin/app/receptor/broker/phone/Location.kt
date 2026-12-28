package app.receptor.broker.phone

import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.R
import app.receptor.broker.risk.requirePermission
import receptor.core.audit.AuditAction
import android.Manifest
import android.location.Location
import android.location.LocationManager
import android.location.LocationRequest
import android.os.CancellationSignal
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.Exit
import receptor.core.modules.places.PlacesEvent
import receptor.core.cli.ArgumentParser
import receptor.core.cli.LocationInput
import receptor.core.cli.Call
import receptor.core.cli.Command
import receptor.core.cli.CommandFailure
import receptor.core.cli.Reason
import receptor.core.cli.Reasons
import receptor.core.cli.Description
import receptor.core.cli.Opt
import receptor.core.cli.Tier
import java.time.Instant
import java.util.concurrent.Executors
import kotlin.coroutines.resume

fun locationJson(l: Location): JsonObject = locationJson(
    l.latitude, l.longitude, l.time, l.provider, l.accuracy.takeIf { l.hasAccuracy() },
    l.altitude.takeIf { l.hasAltitude() }, l.speed.takeIf { l.hasSpeed() }, l.bearing.takeIf { l.hasBearing() },
)

internal fun locationJson(fix: PlacesEvent.Fix): JsonObject = with(fix) {
    locationJson(lat, lon, timeMs, provider, accuracyM, altitudeM, speedMps, bearing)
}

private fun locationJson(
    lat: Double, lon: Double, timeMs: Long, provider: String?, accuracyM: Float?, altitudeM: Double?, speedMps: Float?, bearing: Float?,
): JsonObject = buildJsonObject {
    put("lat", lat)
    put("lon", lon)
    accuracyM?.let { put("accuracy_m", it.toDouble()) }
    altitudeM?.let { put("altitude_m", it) }
    speedMps?.let { put("speed_mps", it.toDouble()) }
    bearing?.let { put("bearing", it.toDouble()) }
    put("time", Instant.ofEpochMilli(timeMs).toString())
    put("age_s", (System.currentTimeMillis() - timeMs) / 1000)
    provider?.let { put("provider", it) }
}

private fun requireLocation(app: BrokerApp) {
    requirePermission(app, Manifest.permission.ACCESS_FINE_LOCATION, "location")
}

class LocFix internal constructor(private val description: () -> Description?, private val fix: suspend (Call) -> Int) : Command() {
    constructor(app: BrokerApp) : this({ Description(app.getString(R.string.approval_check_location)) }, { call -> fixLocation(app, call) })

    override val arguments = locationArguments
    override val name = "loc fix"
    override val summary = "Where the phone is now (a fresh fix)"
    override val tier = Tier.READ
    override val options = listOf(
        Opt("timeout", "SECONDS", "give up after this long (default 30)"),
        Opt("power", "high|balanced|low", "accuracy against battery (default high)"),
    )

    override fun describe(call: Call) = description()

    override suspend fun run(call: Call): Int = fix(call)

    companion object {
        private val locationArguments = ArgumentParser(LocationInput::parse)
        private val executor = Executors.newSingleThreadExecutor()

        private suspend fun fixLocation(app: BrokerApp, call: Call): Int {
            requireLocation(app)
            val lm = app.getSystemService(LocationManager::class.java)
            if (!lm.isLocationEnabled) throw CommandFailure(Exit.UNAVAILABLE, "location is turned off on the phone")
            val input = call.arguments(locationArguments)
            val quality = when (input.quality.getOrThrow()) {
                LocationInput.Quality.HIGH -> LocationRequest.QUALITY_HIGH_ACCURACY
                LocationInput.Quality.BALANCED -> LocationRequest.QUALITY_BALANCED_POWER_ACCURACY
                LocationInput.Quality.LOW -> LocationRequest.QUALITY_LOW_POWER
            }
            val provider = if (lm.hasProvider(LocationManager.FUSED_PROVIDER)) LocationManager.FUSED_PROVIDER else LocationManager.GPS_PROVIDER
            val timeoutMs = input.timeoutMs.getOrThrow()
            val signal = CancellationSignal()
            val fix = withTimeoutOrNull(timeoutMs) {
                suspendCancellableCoroutine<Location?> { cont ->
                    cont.invokeOnCancellation { signal.cancel() }
                    val request = LocationRequest.Builder(0).setQuality(quality).setDurationMillis(timeoutMs).build()
                    try {
                        lm.getCurrentLocation(provider, request, signal, executor) { cont.resume(it) }
                    } catch (e: SecurityException) {
                        BrokerLog.recordEvent("Location request unavailable")
                        cont.resume(null)
                    }
                }
            }
            if (fix == null) {
                signal.cancel()
                throw CommandFailure(Exit.TIMEOUT, "no fix within ${timeoutMs / 1000} s; try 'receptor loc last'")
            }
            app.audit.record(call.caller.connectionId, AuditAction.LOC_FIX, "", "ok")
            call.emit(locationJson(fix))
            return Exit.OK
        }
    }
}

class LocLast(private val app: BrokerApp) : Command() {
    override val name = "loc last"
    override val summary = "The last known position (instant, may be old)"
    override val tier = Tier.READ

    override suspend fun run(call: Call): Int {
        requireLocation(app)
        val lm = app.getSystemService(LocationManager::class.java)
        val best = lm.allProviders.mapNotNull { p -> try { lm.getLastKnownLocation(p) } catch (e: SecurityException) { BrokerLog.recordEvent("Last location lookup unavailable"); null } }
            .maxByOrNull { it.time } ?: throw Reasons.fail(Reason.NOT_FOUND, "There is no known position yet.", "Try 'receptor loc fix'.")
        call.emit(locationJson(best))
        return Exit.OK
    }
}
