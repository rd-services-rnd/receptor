package app.receptor.broker

import receptor.core.modules.places.PlacesEvent
import app.receptor.broker.phone.Places
import app.receptor.broker.storage.SqlOAuthStore
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.abilities.AbilityId
import receptor.core.events.EventFilter

object GeofenceChecks {
    fun verify(app: BrokerApp): Int {
        check(app.triggers.all().isEmpty()) { "Geofence checks need no triggers" }
        val a = app.ids.short(8)
        val b = app.ids.short(8)
        app.createTestConnection(a)
        app.createTestConnection(b)
        val cases = listOf("" to true, " Place " to true, " Place " to false)
        val wasLocationOn = app.prefs.isAbilityOn(AbilityId.LOCATION)
        try {
            app.prefs.setAbility(AbilityId.LOCATION, true)
            for ((name, entering) in cases) {
                Places.addFence(app, a, name, 0.0, 0.0, 150.0)
                Places.addFence(app, b, name, 0.0, 0.0, 150.0)
                val idA = Places.fences(app.db, a).single { it.name == name }.id
                val idB = Places.fences(app.db, b).single { it.name == name }.id
                check(idA != idB)
                val after = app.events.lastSeq()
                Places.record(app, a, name, PlacesEvent.Crossing(idA, entering))
                val rows = app.events.list(a, after, 0, "geofence.*", EventFilter.ALL, 10)
                check(rows.single().type == if (entering) "geofence.enter" else "geofence.exit")
                check(rows.single().data == buildJsonObject { put("name", name) })
                check(app.events.list(b, after, 0, "geofence.*", EventFilter.ALL, 10).isEmpty())
            }
        } finally {
            app.prefs.setAbility(AbilityId.LOCATION, wasLocationOn)
            for (id in listOf(a, b)) {
                Places.fences(app.db, id).forEach { Places.removeFence(app, id, it.name) }
                SqlOAuthStore(app.db, app.sandboxes).deleteConnection(id)
            }
        }
        return cases.size
    }
}
