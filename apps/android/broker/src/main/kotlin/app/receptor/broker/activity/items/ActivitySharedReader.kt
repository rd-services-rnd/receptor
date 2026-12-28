package app.receptor.broker.activity.items

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.R
import app.receptor.broker.shared.DocumentPlace
import receptor.core.activity.ActivityFilePlace
import receptor.core.activity.ActivityItem
import receptor.core.changes.ItemText
import java.io.FileInputStream

internal class ActivitySharedReader(private val app: BrokerApp, private val files: ActivityFileReader) {
    private class Media(val name: String, val sizeBytes: Long?)

    suspend fun readFile(item: ActivityItem.SharedFile, connectionId: String, withPicture: Boolean): ActivityItemReading {
        val place = ActivityFilePlace.buildShared(item.path)
        val parts = item.path.split('/').drop(1)
        val shared = app.sharedFiles.owner.get().listItemsFor(connectionId).firstOrNull { it.name == parts.firstOrNull() }
            ?: return ActivityItemReading.NotShared(ActivityFileFacts.findLook(place.name), place.name)
        val found = DocumentPlace(app.contentResolver, shared).findDocument(parts.drop(1))
            ?: return ActivityItemReading.Missing(ActivityFileFacts.findLook(place.name), place.name)
        val mimeType = app.contentResolver.getType(found.uri) ?: ActivityFileFacts.findMimeType(place.name)
        val look = ActivityFileFacts.toLook(mimeType)
        return ActivityItemReading.Found(
            look, place.name, ActivityFileFacts.buildDetail(app, place, found.facts.sizeBytes, files.findAgentName(connectionId)),
            opening = buildViewer(found.uri, mimeType).takeIf { ActivityFileFacts.canOpen(place.name, mimeType) },
            picture = findPicture(found.uri, withPicture && look == ActivityItemLook.PHOTO),
        )
    }

    suspend fun readPhoto(item: ActivityItem.SharedPhoto, connectionId: String, withPicture: Boolean): ActivityItemReading {
        val original = app.sharedFiles.owner.get().findPhoto(item.id)?.let { readMedia(Uri.parse(it.uri), withPicture, ActivityItemOpening::PickedPhoto) }
        if (original is ActivityItemReading.Found) return original
        val copy = files.read(ActivityItem.File(item.copyPath), connectionId, withPicture)
        return if (copy is ActivityItemReading.Found) copy else original ?: ActivityItemReading.NotShared(ActivityItemLook.PHOTO)
    }

    fun readSaved(item: ActivityItem.SavedMedia, withPicture: Boolean): ActivityItemReading =
        readMedia(Uri.parse(item.uri), withPicture) { uri, _, mimeType -> buildViewer(uri, mimeType) }

    private fun readMedia(
        uri: Uri, withPicture: Boolean, buildOpening: (uri: Uri, name: String, mimeType: String) -> ActivityItemOpening,
    ): ActivityItemReading {
        val media = findMedia(uri) ?: return ActivityItemReading.Missing(ActivityItemLook.PHOTO)
        val mimeType = app.contentResolver.getType(uri) ?: ActivityFileFacts.findMimeType(media.name)
        val look = if (ActivityFileFacts.toLook(mimeType) == ActivityItemLook.VIDEO) ActivityItemLook.VIDEO else ActivityItemLook.PHOTO
        val place = ActivityFilePlace.buildShared(media.name)
        return ActivityItemReading.Found(
            look, media.name,
            ActivityFileFacts.joinDetail(
                ActivityFileFacts.buildDetail(app, place, media.sizeBytes, agentName = "").ifEmpty { null },
                app.getString(R.string.activity_item_photos_app),
            ),
            opening = buildOpening(uri, media.name, mimeType),
            picture = findPicture(uri, withPicture && look == ActivityItemLook.PHOTO),
        )
    }

    private fun findMedia(uri: Uri): Media? = BrokerLog.catchAndRecordFailure("Activity media not found") {
        app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { row ->
            if (row.moveToFirst()) Media(ItemText.toShownLine(row.getString(0).orEmpty()), if (row.isNull(1)) null else row.getLong(1)) else null
        }
    }.getOrNull()

    private fun findPicture(uri: Uri, isWanted: Boolean) = if (!isWanted) null else {
        BrokerLog.catchAndRecordFailure("Activity picture not read") {
            app.contentResolver.openFileDescriptor(uri, "r")?.use { opened -> FileInputStream(opened.fileDescriptor).use(ActivityFileFacts::findPicture) }
        }.getOrNull()
    }

    private fun buildViewer(uri: Uri, mimeType: String) = ActivityItemOpening.Viewer(
        Intent(Intent.ACTION_VIEW).setDataAndType(uri, mimeType).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
    )
}
