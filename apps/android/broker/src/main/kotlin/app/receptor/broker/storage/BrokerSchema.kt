package app.receptor.broker.storage

import app.receptor.broker.upgrade.BrokerUpgrade

object BrokerSchema {
    const val OLDEST_UPGRADABLE_VERSION = 23
    val VERSION: Int = BrokerUpgrade.entries.maxOfOrNull { it.toVersion } ?: OLDEST_UPGRADABLE_VERSION

    val STATEMENTS = listOf(
        "CREATE TABLE clients(client_id TEXT PRIMARY KEY, json TEXT NOT NULL)",
        "CREATE TABLE connections(id TEXT PRIMARY KEY, grant_token TEXT NOT NULL UNIQUE, json TEXT NOT NULL)",
        "CREATE TABLE codes(hash TEXT PRIMARY KEY, connection_id TEXT NOT NULL, expires INTEGER NOT NULL, json TEXT NOT NULL)",
        "CREATE TABLE tokens(hash TEXT PRIMARY KEY, connection_id TEXT NOT NULL, expires INTEGER NOT NULL, json TEXT NOT NULL)",
        "CREATE TABLE audit(seq INTEGER PRIMARY KEY, ts INTEGER NOT NULL, actor TEXT NOT NULL, action TEXT NOT NULL," +
            " detail TEXT NOT NULL, outcome TEXT NOT NULL, prev TEXT NOT NULL, hash TEXT NOT NULL)",
        "CREATE INDEX audit_actor ON audit(actor, seq)",
        "CREATE TABLE kv(k TEXT PRIMARY KEY, v TEXT NOT NULL)",
        "CREATE TABLE links(token TEXT PRIMARY KEY, kind TEXT NOT NULL, path TEXT NOT NULL, sandbox_assignment TEXT," +
            " expires INTEGER NOT NULL, once INTEGER NOT NULL, used INTEGER NOT NULL DEFAULT 0, max_bytes INTEGER NOT NULL DEFAULT 0," +
            " connection_id TEXT NOT NULL, created INTEGER NOT NULL, content_stamp TEXT)",
        "CREATE TABLE events(seq INTEGER PRIMARY KEY AUTOINCREMENT, ts INTEGER NOT NULL, type TEXT NOT NULL," +
            " pkg TEXT, data TEXT NOT NULL, untrusted INTEGER NOT NULL, connection_id TEXT)",
        "CREATE INDEX events_type ON events(type, seq)",
        "CREATE TABLE triggers(id TEXT PRIMARY KEY, name TEXT NOT NULL, on_type TEXT NOT NULL, filter TEXT NOT NULL," +
            " cron TEXT, next_at INTEGER, action TEXT NOT NULL, target TEXT NOT NULL, secret TEXT, timeout_s INTEGER NOT NULL," +
            " connection_id TEXT NOT NULL, created INTEGER NOT NULL, last_run INTEGER, runs INTEGER NOT NULL DEFAULT 0," +
            " owner_approved INTEGER NOT NULL DEFAULT 0)",
        "CREATE TABLE geofences(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, lat REAL NOT NULL, lon REAL NOT NULL, radius REAL NOT NULL, connection_id TEXT NOT NULL, UNIQUE(connection_id, name))",
        "CREATE TABLE health_copies(type TEXT NOT NULL, id TEXT NOT NULL, at INTEGER NOT NULL, fields TEXT NOT NULL, connection_id TEXT NOT NULL, PRIMARY KEY(type, id))",
        "CREATE TABLE undo(id TEXT PRIMARY KEY, at INTEGER NOT NULL, kind TEXT NOT NULL, items TEXT NOT NULL, undone INTEGER NOT NULL DEFAULT 0)",
        "CREATE TABLE activity_items(seq INTEGER PRIMARY KEY, connection_id TEXT NOT NULL, item TEXT, link_id TEXT)",
        "CREATE INDEX activity_items_link ON activity_items(connection_id, link_id)",
        "CREATE TABLE activity_links(connection_id TEXT NOT NULL, id TEXT NOT NULL, kind TEXT NOT NULL, expires INTEGER NOT NULL," +
            " once INTEGER NOT NULL, device TEXT, ended_by TEXT, ended_at INTEGER, PRIMARY KEY(connection_id, id))",
    )
}
