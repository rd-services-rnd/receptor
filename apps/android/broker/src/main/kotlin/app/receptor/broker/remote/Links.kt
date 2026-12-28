package app.receptor.broker.remote

import android.content.ContentValues
import app.receptor.broker.storage.Db
import app.receptor.broker.storage.findConnection
import receptor.core.Ids
import receptor.core.activity.LinkEndCause
import receptor.core.audit.AuditAction
import receptor.core.audit.AuditActor
import receptor.core.files.LinkKind

class Links(private val db: Db, private val ids: Ids) {
    data class Link(
        val token: String,
        val kind: LinkKind,
        val path: String,
        val sandboxAssignment: String?,
        val expires: Long,
        val once: Boolean,
        val used: Boolean,
        val maxBytes: Long,
        val connectionId: String,
        val created: Long,
        val contentStamp: String? = null,
    ) {
        val id: String get() = token.take(ID_LENGTH)
    }

    fun create(kind: LinkKind.Known, path: String, sandboxAssignment: String?, ttlMs: Long, once: Boolean, maxBytes: Long, connectionId: String, contentStamp: String? = null, device: String? = null): Link {
        val now = db.clock.now()
        val link = Link(ids.token(24), kind, path, sandboxAssignment, now + ttlMs, once, false, maxBytes, connectionId, now, contentStamp)
        val values = ContentValues().apply {
            put("token", link.token); put("kind", kind.stored); put("path", path); put("sandbox_assignment", sandboxAssignment)
            put("expires", link.expires); put("once", if (once) 1 else 0); put("max_bytes", maxBytes)
            put("connection_id", connectionId); put("created", now); put("content_stamp", contentStamp)
        }
        db.writeForConnection(connectionId) {
            db.writableDatabase.insertOrThrow("links", null, values)
            db.saveActivityLink(link, device)
        }
        return link
    }

    fun find(token: String): Link? = db.readableDatabase.rawQuery("SELECT $COLS FROM links WHERE token = ?", arrayOf(token)).use {
        if (it.moveToFirst()) read(it) else null
    }

    @Synchronized
    fun open(token: String, kind: LinkKind.Known, consume: Boolean, canServe: (Link) -> Boolean = { true }): Link? {
        val link = find(token) ?: return null
        if (link.kind != kind || link.used || link.expires < db.clock.now() || !canServe(link)) return null
        if (consume && link.once) {
            db.transaction {
                db.writableDatabase.update("links", ContentValues().apply { put("used", 1) }, "token = ?", arrayOf(token))
                db.endActivityLink(link, LinkEndCause.USED)
            }
        }
        return link
    }

    fun deleteExpiredForConnection(connectionId: String) {
        db.writableDatabase.delete("links", "connection_id = ? AND expires < ?", arrayOf(connectionId, db.clock.now().toString()))
    }

    fun listLive(connectionId: String): List<Link> {
        val now = db.clock.now().toString()
        return db.readableDatabase.rawQuery("SELECT $COLS FROM links WHERE connection_id = ? AND used = 0 AND expires >= ? ORDER BY created DESC", arrayOf(connectionId, now)).use { c ->
            buildList { while (c.moveToNext()) add(read(c)) }
        }
    }

    fun findLive(connectionId: String, id: String): Link? = listLive(connectionId).firstOrNull { it.id == id }

    fun revoke(connectionId: String, tokenPrefix: String, cause: LinkEndCause = LinkEndCause.AGENT): Int = db.transaction {
        listLive(connectionId).filter { it.token.startsWith(tokenPrefix) }.forEach { db.endActivityLink(it, cause) }
        db.writableDatabase.delete("links", "connection_id = ? AND substr(token, 1, ?) = ?", arrayOf(connectionId, tokenPrefix.length.toString(), tokenPrefix))
    }

    fun revokeForConnection(connectionId: String): Int = db.transaction {
        db.endActivityLinksForConnection(connectionId, LinkEndCause.AGENT)
        db.deleteFileLinks(connectionId)
    }

    fun revokeAll(): Int = db.transaction {
        db.endAllActivityLinks(LinkEndCause.ACCESS)
        db.writableDatabase.delete("links", null, null)
    }

    private fun read(c: android.database.Cursor) = Link(
        c.getString(0), LinkKind.parse(c.getString(1)), c.getString(2), c.getString(3), c.getLong(4), c.getInt(5) == 1,
        c.getInt(6) == 1, c.getLong(7), c.getString(8), c.getLong(9), c.getString(10),
    )

    companion object {
        const val ID_LENGTH = 8
        private const val COLS = "token, kind, path, sandbox_assignment, expires, once, used, max_bytes, connection_id, created, content_stamp"
    }
}

private fun Db.deleteFileLinks(connectionId: String): Int =
    writableDatabase.delete("links", "connection_id = ?", arrayOf(connectionId))

internal fun Db.endFileLinks(connectionId: String) {
    val active = readableDatabase.rawQuery(
        "SELECT 1 FROM links WHERE connection_id = ? AND used = 0 AND expires >= ? LIMIT 1",
        arrayOf(connectionId, clock.now().toString()),
    ).use { it.moveToFirst() }
    endActivityLinksForConnection(connectionId, LinkEndCause.ACCESS)
    deleteFileLinks(connectionId)
    if (active) findConnection(connectionId)?.let { audit.record(AuditActor.SYSTEM, AuditAction.FILES_ENDED, it.name) }
}
