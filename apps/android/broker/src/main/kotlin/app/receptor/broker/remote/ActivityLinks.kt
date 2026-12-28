package app.receptor.broker.remote

import android.content.ContentValues
import app.receptor.broker.storage.Db
import receptor.core.activity.ActivityLink
import receptor.core.activity.LinkEnd
import receptor.core.activity.LinkEndCause
import receptor.core.files.LinkKind

private const val TABLE = "activity_links"

internal fun Db.saveActivityLink(link: Links.Link, device: String?) {
    val values = ContentValues().apply {
        put("connection_id", link.connectionId); put("id", link.id); put("kind", link.kind.stored)
        put("expires", link.expires); put("once", if (link.once) 1 else 0); put("device", device)
    }
    writableDatabase.insertOrThrow(TABLE, null, values)
}

internal fun Db.endActivityLink(link: Links.Link, cause: LinkEndCause) =
    endWorkingLinks(cause, "connection_id = ? AND id = ?", arrayOf(link.connectionId, link.id))

internal fun Db.endActivityLinksForConnection(connectionId: String, cause: LinkEndCause) =
    endWorkingLinks(cause, "connection_id = ?", arrayOf(connectionId))

internal fun Db.endAllActivityLinks(cause: LinkEndCause) = endWorkingLinks(cause, "1", emptyArray())

private fun Db.endWorkingLinks(cause: LinkEndCause, where: String, args: Array<String>) {
    val now = clock.now()
    val end = ContentValues().apply { put("ended_by", cause.stored); put("ended_at", now) }
    writableDatabase.update(TABLE, end, "$where AND ended_by IS NULL AND expires >= ?", args + now.toString())
}

internal fun Db.findActivityLink(connectionId: String, id: String): ActivityLink? = readableDatabase.rawQuery(
    "SELECT kind, expires, once, device, ended_by, ended_at FROM $TABLE WHERE connection_id = ? AND id = ?", arrayOf(connectionId, id),
).use { row ->
    if (!row.moveToFirst()) return null
    ActivityLink(
        id = id,
        connectionId = connectionId,
        kind = LinkKind.parse(row.getString(0)),
        expiresAtMs = row.getLong(1),
        isOnce = row.getInt(2) == 1,
        device = row.getString(3),
        end = LinkEndCause.find(row.getString(4))?.let { LinkEnd(it, row.getLong(5)) },
    )
}

internal fun Db.deleteActivityLinks(connectionId: String) {
    writableDatabase.delete(TABLE, "connection_id = ?", arrayOf(connectionId))
}
