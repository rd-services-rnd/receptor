package app.receptor.broker.shared

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import app.receptor.broker.BrokerLog
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import receptor.core.ReceptorJson
import receptor.core.shared.IndexedPhoto
import receptor.core.shared.PhotoLabel
import receptor.core.shared.PhotoSearchSwitch
import java.io.File

internal interface PhotoIndexStorage {
    fun listRows(): Map<String, IndexedPhoto>
    fun findRow(id: String): IndexedPhoto? = listRows()[id]
    fun saveRow(row: IndexedPhoto)
    fun deleteIds(ids: Set<String>)
    fun clearSwitchData(switch: PhotoSearchSwitch, otherSwitchOn: Boolean)
    fun clearAll()
    fun sizeBytes(): Long
}

internal fun <T> withPhotoIndexRecovery(
    rebuild: () -> Unit,
    recordFailure: (String) -> Unit = BrokerLog::recordFailure,
    operation: () -> T,
): T = try {
    operation()
} catch (failure: RuntimeException) {
    if (failure !is SQLiteException && failure !is SerializationException) throw failure
    recordFailure("Photo index was corrupt or unknown version and rebuilt")
    rebuild()
    operation()
}

internal class PhotoIndexDb(private val directory: File) : PhotoIndexStorage {
    @Serializable
    private data class StoredLabel(val text: String, val confidence: Float)

    private val indexFile = File(directory, "index.db")
    private val lock = Any()
    private var database: SQLiteDatabase? = null
    private val labels = ListSerializer(StoredLabel.serializer())

    private fun open(): SQLiteDatabase {
        database?.let { return it }
        if (!directory.mkdirs() && !directory.isDirectory) throw SQLiteException("Photo index directory unavailable")
        val db = SQLiteDatabase.openOrCreateDatabase(indexFile.absolutePath, null) {
            throw SQLiteException("Photo index corruption")
        }
        database = db
        db.rawQuery("PRAGMA secure_delete = ON", null).use {
            if (!it.moveToFirst() || it.getInt(0) != 1) throw SQLiteException("Photo index can't erase deleted rows")
        }
        db.rawQuery("PRAGMA quick_check", null).use {
            if (!it.moveToFirst() || it.getString(0) != "ok") throw SQLiteException("Invalid photo index")
        }
        when (db.version) {
            0 -> {
                db.execSQL("CREATE TABLE photos($COLUMNS)")
                db.version = SCHEMA_VERSION
            }
            SCHEMA_VERSION -> Unit
            else -> throw SQLiteException("Unknown photo index version")
        }
        return db
    }

    private fun <T> access(operation: (SQLiteDatabase) -> T): T = synchronized(lock) {
        withPhotoIndexRecovery(::clearAll) { operation(open()) }
    }

    override fun listRows(): Map<String, IndexedPhoto> = access { db ->
        db.rawQuery("SELECT * FROM photos", null).use { rows ->
            buildMap {
                while (rows.moveToNext()) {
                    val photo = rows.toPhoto()
                    put(photo.id, photo)
                }
            }
        }
    }

    override fun findRow(id: String): IndexedPhoto? = access { db ->
        db.rawQuery("SELECT * FROM photos WHERE id = ?", arrayOf(id)).use { rows ->
            if (rows.moveToFirst()) rows.toPhoto() else null
        }
    }

    private fun Cursor.number(index: Int) = if (isNull(index)) null else getLong(index)

    private fun Cursor.toPhoto() = IndexedPhoto(
        id = getString(0),
        uri = getString(1),
        sizeBytes = number(2),
        modifiedMs = number(3),
        takenAtMs = number(4),
        width = getInt(5),
        height = getInt(6),
        labels = getString(7)?.let { json ->
            ReceptorJson.decodeFromString(labels, json).map { PhotoLabel(it.text, it.confidence) }
        },
        labellerVersion = getInt(8),
        recognizedText = getString(9),
        textVersion = getInt(10),
        folderItemId = getString(11),
        isUnreadable = getInt(12) != 0,
        contentHash = getString(13),
    )

    override fun saveRow(row: IndexedPhoto): Unit = access { db ->
        val json = row.labels?.let { values ->
            ReceptorJson.encodeToString(labels, values.map { StoredLabel(it.text, it.confidence) })
        }
        val values = ContentValues().apply {
            put("id", row.id)
            put("uri", row.uri)
            put("content_hash", row.contentHash)
            if (row.sizeBytes == null) putNull("size_bytes") else put("size_bytes", row.sizeBytes)
            if (row.modifiedMs == null) putNull("modified_ms") else put("modified_ms", row.modifiedMs)
            if (row.takenAtMs == null) putNull("taken_at_ms") else put("taken_at_ms", row.takenAtMs)
            put("width", row.width)
            put("height", row.height)
            if (json == null) putNull("labels_json") else put("labels_json", json)
            put("labeller_version", row.labellerVersion)
            if (row.recognizedText == null) putNull("recognized_text") else put("recognized_text", row.recognizedText)
            put("text_version", row.textVersion)
            put("folder_item_id", row.folderItemId)
            put("unreadable", if (row.isUnreadable) 1 else 0)
        }
        db.insertWithOnConflict("photos", null, values, SQLiteDatabase.CONFLICT_REPLACE)
        Unit
    }

    override fun deleteIds(ids: Set<String>) {
        if (ids.isEmpty()) return
        access { db ->
            db.beginTransaction()
            try {
                ids.forEach { db.delete("photos", "id = ?", arrayOf(it)) }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
    }

    override fun clearSwitchData(switch: PhotoSearchSwitch, otherSwitchOn: Boolean) {
        if (!otherSwitchOn) return clearAll()
        synchronized(lock) {
            if (database == null && !indexFile.exists()) return
            val db = withPhotoIndexRecovery(::clearAll) { open() }
            db.execSQL(when (switch) {
                PhotoSearchSwitch.SUBJECT -> "UPDATE photos SET labels_json = NULL, labeller_version = 0"
                PhotoSearchSwitch.TEXT -> "UPDATE photos SET recognized_text = NULL, text_version = 0"
            })
            db.execSQL("VACUUM")
        }
    }

    override fun clearAll() = synchronized(lock) {
        database?.close()
        database = null
        if (directory.exists() && !directory.deleteRecursively()) {
            throw SQLiteException("Photo index could not be removed")
        }
    }

    override fun sizeBytes(): Long = synchronized(lock) {
        directory.listFiles()?.sumOf { it.length() } ?: 0L
    }

    private companion object {
        const val SCHEMA_VERSION = 3
        const val COLUMNS = "id TEXT PRIMARY KEY, uri TEXT NOT NULL, size_bytes INTEGER, modified_ms INTEGER, " +
            "taken_at_ms INTEGER, width INTEGER NOT NULL, height INTEGER NOT NULL, labels_json TEXT, " +
            "labeller_version INTEGER NOT NULL, recognized_text TEXT, text_version INTEGER NOT NULL, " +
            "folder_item_id TEXT, unreadable INTEGER NOT NULL DEFAULT 0, content_hash TEXT"
    }
}
