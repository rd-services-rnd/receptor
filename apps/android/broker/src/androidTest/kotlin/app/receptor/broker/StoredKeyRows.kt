package app.receptor.broker

import app.receptor.broker.storage.Db
import receptor.core.prefs.StoredKey

object StoredKeyRows {
    fun restore(db: Db, key: StoredKey, value: String?) = if (value == null) delete(db, key) else db.save(key, value)

    fun delete(db: Db, key: StoredKey) {
        db.writableDatabase.delete("kv", "k = ?", arrayOf(key.value))
    }
}
