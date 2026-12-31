package app.receptor.broker.upgrade

import android.database.sqlite.SQLiteDatabase
import app.receptor.broker.BrokerLog
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import receptor.core.ReceptorJson

internal fun saveCollectedAt(db: SQLiteDatabase) {
    val rows = db.rawQuery("SELECT id, json FROM connections", null).use { c ->
        buildList { while (c.moveToNext()) add(c.getString(0) to c.getString(1)) }
    }
    rows.forEach { (id, stored) ->
        val saved = findRowWithCollectedAt(stored, BrokerLog::recordFailure) ?: return@forEach
        db.execSQL("UPDATE connections SET json = ? WHERE id = ?", arrayOf(saved, id))
    }
}

internal fun findRowWithCollectedAt(stored: String, recordInputFailure: (String) -> Unit): String? = runCatching {
    val row = ReceptorJson.parseToJsonElement(stored) as JsonObject
    val signedInAt = row["signedInAt"] ?: row.getValue("createdAt")
    val lastUsedAt = row.getValue("lastUsedAt")
    val wasUsedSinceSignIn = lastUsedAt.jsonPrimitive.long > signedInAt.jsonPrimitive.long
    if (COLLECTED_AT in row || !wasUsedSinceSignIn) null else JsonObject(row + (COLLECTED_AT to lastUsedAt)).toString()
}.getOrElse {
    recordInputFailure("Connection row unreadable during upgrade")
    null
}

private const val COLLECTED_AT = "collectedAt"
