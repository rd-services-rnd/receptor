package app.receptor.broker

import app.receptor.broker.events.Triggers
import app.receptor.broker.health.HealthStore
import app.receptor.broker.notify.Notices
import app.receptor.broker.phone.Places
import app.receptor.broker.storage.Db
import receptor.core.prefs.NoticeKind
import receptor.core.prefs.StoredKey.Fixed
import android.content.ContentValues
import kotlinx.serialization.builtins.ListSerializer
import receptor.core.ReceptorJson
import receptor.core.prefs.StoredTracking

object StoredFeatureRowsChecks {
    fun verify(db: Db, app: BrokerApp) {
        db.writableDatabase.insertOrThrow("triggers", null, ContentValues().apply {
            put("id", "boundary-trigger"); put("name", "Test"); put("on_type", "future")
            put("filter", "[\"bad\"]"); putNull("cron"); putNull("next_at")
            put("action", "future"); put("target", "target"); putNull("secret"); put("timeout_s", -1)
            put("connection_id", "boundary-connection"); put("created", -1); putNull("last_run"); put("runs", -1)
        })
        val trigger = Triggers.Trigger("boundary-trigger", "Test", "future", listOf("bad"), null, null, "future", "target", null, -1, "boundary-connection", -1, null, -1, false)
        val triggers = Triggers(app, db)
        check(triggers.all() == listOf(trigger))
        check(triggers.all() == listOf(trigger))
        db.writableDatabase.execSQL("UPDATE triggers SET cron = ?, next_at = ?, last_run = ?", arrayOf<Any>("bad", 0, -1))
        check(triggers.all() == listOf(trigger.copy(cron = "bad", nextAt = 0, lastRun = -1)))
        db.writableDatabase.execSQL("UPDATE triggers SET filter = ?", arrayOf("{}"))
        check(runCatching { triggers.all() }.isFailure)
        check(db.readableDatabase.rawQuery("SELECT filter FROM triggers", null).use { it.moveToFirst(); it.getString(0) } == "{}")
        db.writableDatabase.insertOrThrow("geofences", null, ContentValues().apply {
            put("name", "boundary-place"); put("connection_id", "boundary-connection"); put("lat", 1000.0); put("lon", -1000.0); put("radius", -1.0)
        })
        val fence = Places.Fence(1, "boundary-connection", "boundary-place", 1000.0, -1000.0, -1.0)
        check(Places.fences(db) == listOf(fence))
        check(Places.fences(db) == listOf(fence))
        for ((stored, expectedMs) in mapOf("" to null, "bad" to null, "-1" to null, "59999" to null, "60000" to 60_000L)) {
            db.save(receptor.core.prefs.StoredKey.Family.TRACK_EVERY_MS.toKey("boundary-connection"), stored)
            val interval = when (val input = StoredTracking.parse(db.find(receptor.core.prefs.StoredKey.Family.TRACK_EVERY_MS.toKey("boundary-connection"))) {}) {
                StoredTracking.Off, StoredTracking.Invalid -> null
                is StoredTracking.Every -> input.intervalMs
            }
            check(interval == expectedMs)
            check(db.find(receptor.core.prefs.StoredKey.Family.TRACK_EVERY_MS.toKey("boundary-connection")) == stored)
        }
        val health = HealthStore(app, db)
        check(health.copy("future", "boundary") == null)
        val fields = "{\"time\":\"bad\",\"kg\":\"-1\",\"future\":\"value\"}"
        db.writableDatabase.insertOrThrow("health_copies", null, ContentValues().apply {
            put("type", "future"); put("connection_id", "boundary-connection"); put("id", "boundary"); put("at", -1); put("fields", fields)
        })
        check(health.copy("future", "boundary") == mapOf("time" to "bad", "kg" to "-1", "future" to "value"))
        check(db.readableDatabase.rawQuery("SELECT fields FROM health_copies", null).use { it.moveToFirst(); it.getString(0) } == fields)
        val items = "[{\"type\":\"future\",\"id\":\"boundary\",\"before\":null,\"connectionId\":\"boundary-connection\"}]"
        db.writableDatabase.insertOrThrow("undo", null, ContentValues().apply {
            put("id", "boundary"); put("at", -1); put("kind", "future"); put("items", items); put("undone", 2)
        })
        check(health.undo("boundary") == HealthStore.Undo("boundary", -1, "future", listOf(HealthStore.Item("future", "boundary", null, "boundary-connection")), false))
        check(db.readableDatabase.rawQuery("SELECT items FROM undo", null).use { it.moveToFirst(); it.getString(0) } == items)
        val notices = Notices(app, db)
        val stored = "[{\"key\":\"boundary\",\"kind\":\"future\",\"at\":-1,\"unknown\":true}]"
        db.save(Fixed.NOTICES, stored)
        val notice = Notices.Notice("boundary", NoticeKind.Unknown("future"), at = -1)
        check(notices.all() == listOf(notice))
        check(db.find(Fixed.NOTICES) == stored)
        check(ReceptorJson.encodeToString(ListSerializer(Notices.Notice.serializer()), listOf(notice)) ==
            "[{\"key\":\"boundary\",\"kind\":\"future\",\"connectionId\":\"\",\"subject\":\"\",\"text\":\"\",\"at\":-1}]")
        for (malformed in listOf("", "null", "{}", "[{}]")) {
            db.save(Fixed.NOTICES, malformed)
            check(notices.all().isEmpty())
            check(db.find(Fixed.NOTICES) == malformed)
        }
    }
}
