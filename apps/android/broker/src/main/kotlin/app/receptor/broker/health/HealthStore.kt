package app.receptor.broker.health

import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.storage.Db
import receptor.core.audit.AuditAction
import receptor.core.audit.AuditActor
import android.content.ContentValues
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import receptor.core.cli.Reason
import receptor.core.cli.Reasons
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import receptor.core.ReceptorJson
import receptor.core.prefs.StoredHealthTime

class HealthStore(private val app: BrokerApp, private val database: Db = app.db) {
    @Serializable
    data class Item(
        val type: String,
        val id: String,
        val before: Map<String, String>?,
        val connectionId: String,
        val known: Boolean = true,
    )

    private val writes = Mutex()

    suspend fun <T> withWriteLock(block: suspend () -> T): T = writes.withLock { block() }

    fun findOwner(type: String, id: String): String? =
        db.rawQuery("SELECT connection_id FROM health_copies WHERE type = ? AND id = ?", arrayOf(type, id)).use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }

    fun requireWritableId(type: String, id: String, connectionId: String) {
        val owner = findOwner(type, id)
        if (owner != null && owner != connectionId) {
            throw Reasons.fail(FOREIGN_ID_REFUSAL, "That health record ID is unavailable. Choose a different ID.")
        }
    }

    private val map = MapSerializer(String.serializer(), String.serializer())
    private val db get() = database.writableDatabase

    fun copy(type: String, id: String): Map<String, String>? =
        db.rawQuery("SELECT fields FROM health_copies WHERE type = ? AND id = ?", arrayOf(type, id)).use { c ->
            if (c.moveToFirst()) decodeOrRecordUnreadable(map, c.getString(0)) else null
        }

    fun keep(type: String, id: String, connectionId: String, f: Fields, names: List<String>) {
        val fields = names.mapNotNull { n -> f.get(n)?.let { n to it } }.toMap().toMutableMap()
        if ("time" !in fields) fields["time"] = java.time.Instant.now().toString()
        db.insertWithOnConflict("health_copies", null, ContentValues().apply {
            put("type", type); put("id", id); put("connection_id", connectionId); put("at", whenOf(fields)); put("fields", ReceptorJson.encodeToString(map, fields))
        }, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun forget(type: String, id: String) {
        db.delete("health_copies", "type = ? AND id = ?", arrayOf(type, id))
    }

    fun idsBetween(type: String, connectionId: String, from: Long, until: Long): List<String> =
        db.rawQuery("SELECT id FROM health_copies WHERE type = ? AND connection_id = ? AND at >= ? AND at < ? ORDER BY at", arrayOf(type, connectionId, from.toString(), until.toString())).use { c ->
            buildList { while (c.moveToNext()) add(c.getString(0)) }
        }

    private fun <T> decodeOrRecordUnreadable(serializer: KSerializer<T>, stored: String): T? = try {
        ReceptorJson.decodeFromString(serializer, stored)
    } catch (_: SerializationException) {
        BrokerLog.recordFailure("Stored health record is unreadable")
        null
    }

    fun remember(kind: String, items: List<Item>): String? {
        val id = app.ids.short(10)
        val now = System.currentTimeMillis()
        val row = db.insert("undo", null, ContentValues().apply {
            put("id", id); put("at", now); put("kind", kind); put("items", ReceptorJson.encodeToString(ListSerializer(Item.serializer()), items))
        })
        db.delete("undo", "at < ?", arrayOf((now - KEEP_MS).toString()))
        if (row == INSERT_FAILED) {
            BrokerLog.recordFailure("Health undo could not be saved")
            return null
        }
        return id
    }

    data class Undo(val id: String, val at: Long, val kind: String, val items: List<Item>, val undone: Boolean) {
        val until get() = at + KEEP_MS
        val possible get() = items.any { it.known }

        fun listLatestFirst(): List<Item> = items.filter { it.known }.asReversed()
    }

    fun undo(id: String): Undo? = db.rawQuery("SELECT id, at, kind, items, undone FROM undo WHERE id = ?", arrayOf(id)).use { c ->
        if (!c.moveToFirst()) return null
        val items = decodeOrRecordUnreadable(ListSerializer(Item.serializer()), c.getString(3)) ?: return null
        Undo(c.getString(0), c.getLong(1), c.getString(2), items, c.getInt(4) == 1)
    }

    suspend fun apply(id: String): String = withWriteLock { applyUndo(id) }

    private suspend fun applyUndo(id: String): String {
        val u = undo(id) ?: return "This can't be put back."
        if (u.undone) return "Already put back."
        if (System.currentTimeMillis() > u.until) return "This can't be put back."
        val known = u.listLatestFirst()
        if (known.any { item -> findOwner(item.type, item.id)?.let { it != item.connectionId } == true }) {
            return "This can't be put back."
        }
        val writer = HealthWrite(app)
        val (client, _) = healthClientFor(u.items.first().type)
        for (item in known) {
            val before = item.before
            if (before == null) {
                deleteOnlyReceptorsOwnRecords(client, HealthRecordTypes.writable[item.type]!!, listOf(item.id))
                forget(item.type, item.id)
            } else writer.restore(item.type, item.id, item.connectionId, before)
        }
        db.execSQL("UPDATE undo SET undone = 1 WHERE id = ?", arrayOf(id))
        val sentence = buildUndoSentence(u)
        app.audit.record(AuditActor.OWNER, AuditAction.UNDO, sentence)
        app.changed()
        return sentence
    }

    private suspend fun healthClientFor(type: String) = healthClient(app) to HealthRecordTypes.writable[type]

    companion object {
        const val KEEP_MS = 30L * 86_400_000
        private const val INSERT_FAILED = -1L
        val FOREIGN_ID_REFUSAL = Reason.NOT_FOUND

        private fun whenOf(fields: Map<String, String>): Long =
            StoredHealthTime.parse(fields["time"], System::currentTimeMillis, java.time.ZoneId::systemDefault) {
                BrokerLog.recordFailure(it)
            }
    }
}
