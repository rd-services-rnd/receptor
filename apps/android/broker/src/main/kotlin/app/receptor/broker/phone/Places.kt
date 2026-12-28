package app.receptor.broker.phone

import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import receptor.core.cli.Reason
import receptor.core.cli.Reasons
import app.receptor.broker.storage.Db
import receptor.core.events.EventKind
import receptor.core.prefs.StoredKey.Family
import android.content.ContentValues
import receptor.core.modules.places.PlacesEvent
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.android.GeofenceInput
import receptor.core.Exit
import receptor.core.cli.Call
import receptor.core.cli.Command
import receptor.core.cli.CommandFailure
import receptor.core.cli.Opt
import receptor.core.cli.Tier
import receptor.core.cli.SinceInput
import receptor.core.cli.ArgumentParser
import receptor.core.cli.PlaceInput
import receptor.core.prefs.StoredTracking

object Places {
    data class Fence(val id: Int, val connectionId: String, val name: String, val lat: Double, val lon: Double, val radius: Double)

    private const val FENCE_COLUMNS = "id, connection_id, name, lat, lon, radius"

    private fun readFence(c: android.database.Cursor) =
        Fence(c.getInt(0), c.getString(1), c.getString(2), c.getDouble(3), c.getDouble(4), c.getDouble(5))

    internal fun fences(db: Db, connectionId: String? = null): List<Fence> {
        val (where, args) = if (connectionId == null) "" to null else "WHERE connection_id = ?" to arrayOf(connectionId)
        return db.readableDatabase.rawQuery("SELECT $FENCE_COLUMNS FROM geofences $where", args).use { c ->
            buildList { while (c.moveToNext()) add(readFence(c)) }
        }
    }

    @Synchronized
    fun addFence(app: BrokerApp, connectionId: String, name: String, lat: Double, lon: Double, radius: Double) {
        app.db.writeForConnection(connectionId) {
            val db = app.db.writableDatabase
            val values = ContentValues().apply { put("lat", lat); put("lon", lon); put("radius", radius) }
            val existing = fences(app.db, connectionId).firstOrNull { it.name == name }
            if (existing == null) {
                values.put("name", name)
                values.put("connection_id", connectionId)
                db.insertOrThrow("geofences", null, values)
            } else {
                db.update("geofences", values, "id = ?", arrayOf(existing.id.toString()))
            }
        }
    }

    @Synchronized
    fun removeFence(app: BrokerApp, connectionId: String, name: String): Int {
        val fence = fences(app.db, connectionId).firstOrNull { it.name == name } ?: return 0
        return app.db.writableDatabase.delete("geofences", "id = ?", arrayOf(fence.id.toString()))
    }

    internal fun trackingIntervals(app: BrokerApp): Map<String, Long> = buildMap {
        for (connection in app.auth.connections()) {
            val stored = app.db.find(Family.TRACK_EVERY_MS.toKey(connection.id))
            val tracking = StoredTracking.parse(stored) { BrokerLog.recordFailure(it) }
            if (tracking is StoredTracking.Every) put(connection.id, tracking.intervalMs)
        }
    }

    fun stopTracking(app: BrokerApp, connectionId: String) {
        app.db.delete(Family.TRACK_EVERY_MS.toKey(connectionId))
    }

    internal fun record(app: BrokerApp, id: String, name: String?, event: PlacesEvent) {
        when (event) {
            is PlacesEvent.Crossing -> {
                val input = GeofenceInput.parse(name) { event.entering }
                if (input is GeofenceInput.Crossing) app.events.record(input.direction.event,
                    data = buildJsonObject { put("name", input.name) }, connectionId = id)
            }
            is PlacesEvent.Fix -> app.events.record(EventKind.LOCATION, data = locationJson(event), connectionId = id)
        }
    }
}

class LocGeofenceAdd internal constructor(private val access: () -> PlacesAccess) : Command() {
    constructor(app: BrokerApp) : this({ app.places })

    override val arguments = ArgumentParser(PlaceInput::parseFence)
    override val name = "loc geofence add"
    override val usage = "<name>"
    override val summary = "Record geofence.enter and geofence.exit events for a place"
    override val tier = Tier.ACT
    override val options = listOf(
        Opt("lat", "DEGREES", "latitude"), Opt("lon", "DEGREES", "longitude"),
        Opt("radius", "METRES", "radius (default 150, at least 50)"),
    )

    override suspend fun run(call: Call): Int {
        val change = access().start {
            val fence = call.arguments(arguments).getOrThrow()
            if (!fence.radiusM.toFloat().isFinite()) throw CommandFailure(Exit.USAGE, "--radius must be a positive number")
            PlacesChange.Add(PlaceKey(call.caller.connectionId, fence.name), PlaceArea(fence.lat, fence.lon, fence.radiusM))
        }
        call.out("watching '${change.key.name}' (${change.area.radiusM.toInt()} m)")
        return Exit.OK
    }
}

internal fun backgroundLocationUnavailable() =
    Reasons.fail(Reason.UNAVAILABLE, "This command needs background location.", "Use 'receptor loc fix' for the current location.")

class LocGeofenceList(private val app: BrokerApp) : Command() {
    override val name = "loc geofence list"
    override val summary = "Saved places"
    override val tier = Tier.READ

    override suspend fun run(call: Call): Int {
        call.emitList(Places.fences(app.db, call.caller.connectionId).map { buildJsonObject { put("name", it.name); put("lat", it.lat); put("lon", it.lon); put("radius_m", it.radius) } })
        return Exit.OK
    }
}

class LocGeofenceRemove(private val app: BrokerApp) : Command() {
    override val arguments = ArgumentParser(PlaceInput::parseRemove)
    override val name = "loc geofence remove"
    override val usage = "<name>"
    override val summary = "Stop watching a place"
    override val tier = Tier.ACT

    override suspend fun run(call: Call): Int {
        val name = call.arguments(arguments).getOrThrow()
        val n = app.places.remove { Places.removeFence(app, call.caller.connectionId, name) }
        if (n == 0) throw CommandFailure(Exit.FAILED, "no such place")
        call.out("removed")
        return Exit.OK
    }
}

class LocTrack internal constructor(private val access: () -> PlacesAccess, private val stop: suspend (String) -> Unit) : Command() {
    constructor(app: BrokerApp) : this({ app.places }, { id ->
        app.places.remove { Places.stopTracking(app, id) }
    })

    override val arguments = ArgumentParser(PlaceInput::parseTracking)
    override val name = "loc track"
    override val summary = "Keep a location history in the journal ('location' events)"
    override val tier = Tier.ACT
    override val options = listOf(Opt("every", "DURATION", "how often (default 15m, at least 1m)"), Opt("off", null, "stop tracking"))

    override suspend fun run(call: Call): Int {
        val input = call.arguments(arguments)
        val id = call.caller.connectionId
        when (input) {
            PlaceInput.Tracking.Off -> {
                stop(id)
                call.out("tracking off")
            }
            is PlaceInput.Tracking.Every -> {
                val change = access().start { PlacesChange.Track(id, input.intervalMs.getOrThrow()) }
                call.out("tracking every ${change.intervalMs / 60_000} min; read it with 'receptor loc history'")
            }
        }
        return Exit.OK
    }
}

class LocHistory(private val app: BrokerApp) : Command() {
    override val arguments = ArgumentParser(SinceInput::parse)
    override val name = "loc history"
    override val summary = "Saved location history (default: last 24 hours)"
    override val tier = Tier.READ
    override val listing = true

    override suspend fun run(call: Call): Int {
        val since = call.arguments(arguments).getOrThrow().toEpochMillis(
            { System.currentTimeMillis() - 86_400_000 }, System::currentTimeMillis, java.time.ZoneId::systemDefault)
        val rows = app.events.list(call.caller.connectionId, 0, since, "location", receptor.core.events.EventFilter.ALL, call.limit ?: 5000)
        call.emitList(rows.map { it.toJson() }, empty = "(no saved location history)")
        return Exit.OK
    }
}
