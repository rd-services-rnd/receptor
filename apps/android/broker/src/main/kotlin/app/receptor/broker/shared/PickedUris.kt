package app.receptor.broker.shared

import android.content.ContentResolver
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore.MediaColumns
import android.provider.OpenableColumns
import app.receptor.broker.BrokerLog
import receptor.core.shared.PickedItem
import receptor.core.shared.SharedPhoto

internal class PickedUris(getResolver: () -> ContentResolver) {
    private val resolver by lazy(getResolver)

    fun findFolder(tree: Uri): PickedItem? = keepAndRead(tree) {
        val folder = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        PickedItem(readName(folder, DocumentsContract.Document.COLUMN_DISPLAY_NAME), isFolder = true, tree.toString())
    }

    fun findFile(uri: Uri): PickedItem? = keepAndRead(uri) {
        PickedItem(readName(uri, OpenableColumns.DISPLAY_NAME), isFolder = false, uri.toString())
    }

    fun findPhoto(uri: Uri, id: String): SharedPhoto? = keepAndRead(uri) {
        checkNotNull(resolver.query(uri, null, null, null, null)).use { row ->
            check(row.moveToFirst()) { "Picked photo has no row" }
            val width = row.findNumber(MediaColumns.WIDTH)?.toInt() ?: 0
            val height = row.findNumber(MediaColumns.HEIGHT)?.toInt() ?: 0
            val isOnItsSide = row.findNumber(MediaColumns.ORIENTATION) in SIDEWAYS_DEGREES
            SharedPhoto(id, uri.toString(), if (isOnItsSide) height else width, if (isOnItsSide) width else height, row.findNumber(MediaColumns.DATE_TAKEN)?.takeIf { it > 0 })
        }
    }

    fun release(uris: Set<String>) {
        if (uris.isNotEmpty()) releaseWhere { it in uris }
    }

    fun releaseAllExcept(uris: Set<String>) = releaseWhere { it !in uris }

    private fun releaseWhere(isUnwanted: (String) -> Boolean) {
        resolver.persistedUriPermissions.map { it.uri }.filter { isUnwanted(it.toString()) }.forEach { uri ->
            BrokerLog.runOrLetRecorderHandleFailure("Picked file access not released") {
                resolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
    }

    private fun <T> keepAndRead(uri: Uri, read: () -> T): T? = BrokerLog.catchAndRecordFailure("Picked file could not be kept") {
        resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        read()
    }.getOrNull()

    private fun readName(uri: Uri, column: String): String =
        checkNotNull(resolver.query(uri, arrayOf(column), null, null, null)).use { row ->
            check(row.moveToFirst()) { "Picked file has no row" }
            row.getString(0).orEmpty()
        }

    private fun Cursor.findNumber(column: String): Long? {
        val index = getColumnIndex(column)
        return if (index < 0 || isNull(index)) null else getLong(index)
    }

    private companion object {
        val SIDEWAYS_DEGREES = setOf(90L, 270L)
    }
}
