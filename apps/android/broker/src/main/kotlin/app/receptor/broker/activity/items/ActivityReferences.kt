package app.receptor.broker.activity.items

import android.content.ContentValues
import android.database.Cursor
import app.receptor.broker.BrokerLog
import app.receptor.broker.remote.deleteActivityLinks
import app.receptor.broker.remote.findActivityLink
import app.receptor.broker.storage.Db
import receptor.core.activity.ActivityItem
import receptor.core.activity.ActivityLink
import receptor.core.activity.ActivitySubject
import receptor.core.audit.AuditEntry
import receptor.core.files.LinkKind

internal data class ActivityEntryItems(val connectionId: String, val items: List<ActivityItem>, val link: ActivityLink?)

internal class ActivityReferences(private val db: Db) {
    fun add(entry: AuditEntry, subject: ActivitySubject) {
        val values = ContentValues().apply {
            put("seq", entry.seq); put("connection_id", entry.actor); put("item", subject.item?.toStored()); put("link_id", subject.linkId)
        }
        BrokerLog.catchAndRecordFailure("Activity reference not saved") {
            db.writeIfConnectionExists(entry.actor) { db.writableDatabase.insertOrThrow(TABLE, null, values) }
        }
    }

    fun findEntry(seq: Long): ActivityEntryItems? {
        val (connectionId, item, linkId) = db.readableDatabase.rawQuery(
            "SELECT connection_id, item, link_id FROM $TABLE WHERE seq = ?", arrayOf(seq.toString()),
        ).use { if (it.moveToFirst()) Triple(it.getString(0), it.findItem(1), it.getString(2)) else null } ?: return null
        val link = linkId?.let { db.findActivityLink(connectionId, it) }
        val items = if (item == null && link?.kind == LinkKind.Known.UPLOAD) listReceived(link) else listOfNotNull(item)
        return ActivityEntryItems(connectionId, items, link)
    }

    private fun listReceived(link: ActivityLink): List<ActivityItem> = db.readableDatabase.rawQuery(
        "SELECT item FROM $TABLE WHERE connection_id = ? AND link_id = ? AND item IS NOT NULL ORDER BY seq", arrayOf(link.connectionId, link.id),
    ).use { rows -> buildList { while (rows.moveToNext()) rows.findItem(0)?.let(::add) } }

    private fun Cursor.findItem(column: Int): ActivityItem? =
        getString(column)?.let { ActivityItem.parse(it, BrokerLog::recordFailure) }

    companion object {
        internal const val TABLE = "activity_items"
    }
}

internal fun Db.deleteActivityReferences(connectionId: String) {
    writableDatabase.delete(ActivityReferences.TABLE, "connection_id = ?", arrayOf(connectionId))
    deleteActivityLinks(connectionId)
}
