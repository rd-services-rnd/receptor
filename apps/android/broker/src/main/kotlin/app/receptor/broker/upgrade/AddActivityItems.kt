package app.receptor.broker.upgrade

import android.database.sqlite.SQLiteDatabase

internal fun addActivityItems(db: SQLiteDatabase) {
    db.execSQL("CREATE TABLE activity_items(seq INTEGER PRIMARY KEY, connection_id TEXT NOT NULL, item TEXT, link_id TEXT)")
    db.execSQL("CREATE INDEX activity_items_link ON activity_items(connection_id, link_id)")
    db.execSQL(
        "CREATE TABLE activity_links(connection_id TEXT NOT NULL, id TEXT NOT NULL, kind TEXT NOT NULL, expires INTEGER NOT NULL," +
            " once INTEGER NOT NULL, device TEXT, ended_by TEXT, ended_at INTEGER, PRIMARY KEY(connection_id, id))",
    )
}
