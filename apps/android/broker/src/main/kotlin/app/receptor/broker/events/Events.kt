package app.receptor.broker.events

import app.receptor.broker.abilities.Abilities
import app.receptor.broker.BrokerApp
import app.receptor.broker.NotifListener
import receptor.core.wire.Wire
import receptor.core.apps.AppLabels.Fallback
import receptor.core.apps.SystemPackages
import android.app.Notification
import android.content.ContentValues
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.ReceptorJson
import receptor.core.events.EventFilter
import receptor.core.events.EventKind
import java.time.Instant

class Events(private val app: BrokerApp) : EventJournal {
    data class Event(val seq: Long, val ts: Long, val type: String, val pkg: String?, val data: JsonObject, val untrusted: Boolean, val connectionId: String?) {
        fun toJson(): JsonObject = JsonObject(buildMap {
            put("seq", JsonPrimitive(seq))
            put("time", JsonPrimitive(Instant.ofEpochMilli(ts).toString()))
            put("type", JsonPrimitive(type))
            pkg?.let { put("package", JsonPrimitive(it)) }
            putAll(data)
            if (untrusted) put("untrusted", JsonPrimitive(true))
        })
    }

    private val latest = MutableStateFlow(0L)
    @Volatile var foregroundPackage: String? = null
        private set

    init {
        latest.value = app.db.readableDatabase.rawQuery("SELECT COALESCE(MAX(seq), 0) FROM events", null).use { it.moveToFirst(); it.getLong(0) }
    }

    override fun lastSeq() = latest.value

    fun record(kind: EventKind, pkg: String? = null, data: JsonObject = JsonObject(emptyMap()), untrusted: Boolean = false, connectionId: String? = null): Long {
        if (pkg != null && (app.denyList.isDenied(pkg) || pkg in Wire.RECEPTOR_PACKAGES)) return -1
        if (connectionId == null && !kind.isRecordable(app.prefs::isAbilityOn)) return -1
        if (connectionId != null && !kind.isRecordable(Abilities.listChosenForAgent(app, connectionId)::contains)) return -1
        val ts = System.currentTimeMillis()
        val seq = synchronized(this) {
            app.db.writableDatabase.insertOrThrow("events", null, ContentValues().apply {
                put("ts", ts); put("type", kind.type); put("pkg", pkg)
                put("connection_id", connectionId)
                put("data", ReceptorJson.encodeToString(JsonObject.serializer(), data)); put("untrusted", if (untrusted) 1 else 0)
            }).also { latest.value = it }
        }
        app.triggers.onEvent(Event(seq, ts, kind.type, pkg, data, untrusted, connectionId))
        return seq
    }

    override fun list(connectionId: String, afterSeq: Long, sinceMs: Long, type: String?, filter: EventFilter, limit: Int): List<Event> {
        val abilitiesOn = Abilities.listChosenForAgent(app, connectionId)
        val hiddenPackages = app.denyList.listHiddenPackages()
        val out = mutableListOf<Event>()
        app.db.readableDatabase.rawQuery(
            "SELECT seq, ts, type, pkg, data, untrusted, connection_id FROM events WHERE seq > ? AND ts >= ? AND (connection_id IS NULL OR connection_id = ?) ORDER BY seq LIMIT 50000",
            arrayOf(afterSeq.toString(), sinceMs.toString(), connectionId),
        ).use { c ->
            while (c.moveToNext() && out.size < limit) {
                if (c.getString(3) in hiddenPackages) continue
                val e = Event(c.getLong(0), c.getLong(1), c.getString(2), c.getString(3),
                    ReceptorJson.parseToJsonElement(c.getString(4)) as JsonObject, c.getInt(5) == 1, c.getString(6))
                if ((type == null || EventFilter.typeMatches(type, e.type)) && filter.matches(e.type, e.data) && EventKind.isReadableWith(e.type, abilitiesOn)) out += e
            }
        }
        return out
    }

    override suspend fun wait(connectionId: String, afterSeq: Long, type: String?, filter: EventFilter, timeoutMs: Long, limit: Int): List<Event> =
        withTimeoutOrNull(timeoutMs) {
            var cursor = afterSeq
            while (true) {
                val committedUpTo = latest.value
                val found = list(connectionId, cursor, 0, type, filter, limit)
                if (found.isNotEmpty()) return@withTimeoutOrNull found
                cursor = maxOf(cursor, committedUpTo)
                latest.first { it > committedUpTo }
            }
            @Suppress("UNREACHABLE_CODE")
            emptyList()
        } ?: emptyList()

    fun prune() {
        val cutoff = System.currentTimeMillis() - RETENTION_MS
        app.db.writableDatabase.delete("events", "ts < ?", arrayOf(cutoff.toString()))
        app.db.writableDatabase.execSQL("DELETE FROM events WHERE seq <= (SELECT MAX(seq) FROM events) - $MAX_EVENTS")
    }

    fun notificationPosted(sbn: StatusBarNotification) {
        val n = sbn.notification
        app.recentCodes.see(NotifListener.listTexts(n))
        if (sbn.isOngoing || n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val d = NotifListener.describe(app, sbn, full = false)
        record(EventKind.NOTIFICATION_POSTED, sbn.packageName, JsonObject(d - setOf("time", "package", "untrusted")), untrusted = true)
    }

    fun notificationRemoved(sbn: StatusBarNotification) {
        if (sbn.isOngoing) return
        record(EventKind.NOTIFICATION_REMOVED, sbn.packageName, buildJsonObject { put("id", NotifListener.idOf(sbn)) })
    }

    fun foreground(pkg: String) {
        if (pkg == foregroundPackage || pkg == SystemPackages.SYSTEM_UI) return
        foregroundPackage = pkg
        record(EventKind.APP_FOREGROUND, pkg, buildJsonObject { put("app", app.labels.readOrUsePackageName(pkg, Fallback.MISSING_PACKAGE)) })
    }

    companion object {
        const val RETENTION_MS = 30L * 24 * 3600_000
        const val MAX_EVENTS = 200_000
    }
}
