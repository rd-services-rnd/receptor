package app.receptor.broker.activity.items

import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import receptor.core.activity.ActivityItem

internal class ActivityItemReader(app: BrokerApp) {
    private val files = ActivityFileReader(app)
    private val shared = ActivitySharedReader(app, files)
    private val records = ActivityRecordReader(app)

    suspend fun read(item: ActivityItem, connectionId: String, withPicture: Boolean): ActivityItemReading = withContext(Dispatchers.IO) {
        BrokerLog.catchAndRecordFailureRethrowingCancellation("Activity item not read") {
            when (item) {
                is ActivityItem.File -> files.read(item, connectionId, withPicture)
                is ActivityItem.SharedFile -> shared.readFile(item, connectionId, withPicture)
                is ActivityItem.SharedPhoto -> shared.readPhoto(item, connectionId, withPicture)
                is ActivityItem.SavedMedia -> shared.readSaved(item, withPicture)
                is ActivityItem.Contact -> records.readContact(item)
                is ActivityItem.Event -> records.readEvent(item)
            }
        }.getOrElse { ActivityItemReading.Unreadable(findLook(item)) }
    }

    companion object {
        fun findLook(item: ActivityItem): ActivityItemLook = when (item) {
            is ActivityItem.File -> ActivityFileFacts.findLook(item.path)
            is ActivityItem.SharedFile -> ActivityFileFacts.findLook(item.path)
            is ActivityItem.SharedPhoto -> if (ActivityFileFacts.findLook(item.copyPath) == ActivityItemLook.VIDEO) ActivityItemLook.VIDEO else ActivityItemLook.PHOTO
            is ActivityItem.SavedMedia -> if (VIDEO_COLLECTION in item.uri) ActivityItemLook.VIDEO else ActivityItemLook.PHOTO
            is ActivityItem.Contact -> ActivityItemLook.CONTACT
            is ActivityItem.Event -> ActivityItemLook.EVENT
        }

        private const val VIDEO_COLLECTION = "/video/"
    }
}
