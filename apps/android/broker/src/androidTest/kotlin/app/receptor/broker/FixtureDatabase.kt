package app.receptor.broker

import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import app.receptor.broker.storage.Db
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import receptor.core.storage.SchemaFixture
import java.io.File

class FixtureDatabase(private val context: Context, val fixture: SchemaFixture) {
    val file: File = File(context.cacheDir, "fixture-${fixture.version}.db")

    fun create() {
        SQLiteDatabase.deleteDatabase(file)
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            fixture.schema.forEach(db::execSQL)
            fixture.tables.forEach { (table, rows) -> rows.forEach { db.insertOrThrow(table, null, toContentValues(it)) } }
            db.version = fixture.version
        }
    }

    fun open(): Db = Db(object : ContextWrapper(context) {
        override fun getDatabasePath(name: String) = file
    })

    fun delete() {
        SQLiteDatabase.deleteDatabase(file)
    }

    companion object {
        fun read(context: Context, version: Int): SchemaFixture =
            SchemaFixture.parse(context.assets.open(SchemaFixture.toFileName(version)).bufferedReader().use { it.readText() })

        fun listRows(db: SQLiteDatabase, table: String): List<Map<String, String?>> =
            db.rawQuery("SELECT * FROM \"$table\" ORDER BY rowid", null).use { c ->
                buildList { while (c.moveToNext()) add(c.columnNames.indices.associate { c.getColumnName(it) to readText(c, it) }) }
            }

        fun toTextRows(rows: List<Map<String, JsonPrimitive>>): List<Map<String, String?>> =
            rows.map { row -> row.mapValues { (_, value) -> if (value is JsonNull) null else value.content } }

        private fun readText(c: Cursor, index: Int): String? = when (c.getType(index)) {
            Cursor.FIELD_TYPE_NULL -> null
            Cursor.FIELD_TYPE_INTEGER -> c.getLong(index).toString()
            Cursor.FIELD_TYPE_FLOAT -> c.getDouble(index).toString()
            else -> c.getString(index)
        }

        private fun toContentValues(row: Map<String, JsonPrimitive>) = ContentValues().apply {
            row.forEach { (column, value) ->
                when {
                    value is JsonNull -> putNull(column)
                    value.isString -> put(column, value.content)
                    value.longOrNull != null -> put(column, value.longOrNull)
                    else -> put(column, requireNotNull(value.doubleOrNull) { "Unsupported fixture value in $column" })
                }
            }
        }
    }
}
