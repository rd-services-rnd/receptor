package app.receptor.broker.activity.items

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.text.format.Formatter
import android.webkit.MimeTypeMap
import app.receptor.androidkit.AndroidImageCodec
import app.receptor.broker.BrokerLog
import app.receptor.broker.R
import receptor.core.activity.ActivityFilePlace
import receptor.core.activity.ActivityFolder
import java.io.FileInputStream

internal object ActivityFileFacts {
    private const val SEPARATOR = " · "
    private const val PICTURE_MAX_PX = 1200
    private const val UNKNOWN_TYPE = "application/octet-stream"
    private const val APK_TYPE = "application/vnd.android.package-archive"
    private val images = AndroidImageCodec(BrokerLog::recordFailure)

    fun findMimeType(name: String): String =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: UNKNOWN_TYPE

    fun findLook(name: String): ActivityItemLook = toLook(findMimeType(name))

    fun toLook(mimeType: String): ActivityItemLook = when {
        mimeType.startsWith("image/") -> ActivityItemLook.PHOTO
        mimeType.startsWith("video/") -> ActivityItemLook.VIDEO
        else -> ActivityItemLook.FILE
    }

    fun canOpen(name: String, mimeType: String): Boolean = mimeType != APK_TYPE && !name.endsWith(".apk", ignoreCase = true)

    fun buildDetail(context: Context, place: ActivityFilePlace, sizeBytes: Long?, agentName: String): String = joinDetail(
        ActivityFilePlace.findKind(place.name), sizeBytes?.let { Formatter.formatShortFileSize(context, it) }, findFolderText(context, place.folder, agentName),
    )

    fun buildFolderDetail(context: Context, place: ActivityFilePlace, agentName: String): String =
        joinDetail(context.getString(R.string.activity_item_folder), findFolderText(context, place.folder, agentName))

    fun joinDetail(vararg parts: String?): String = parts.filterNotNull().joinToString(SEPARATOR)

    fun findPicture(stream: FileInputStream): Bitmap? =
        images.render(stream.channel, PICTURE_MAX_PX, crop = null)?.let { BitmapFactory.decodeByteArray(it.bytes, 0, it.bytes.size) }

    private fun findFolderText(context: Context, folder: ActivityFolder, agentName: String): String? = when (folder) {
        ActivityFolder.Agent -> context.getString(R.string.activity_item_agent_folder, agentName)
        is ActivityFolder.Named -> folder.name
        ActivityFolder.Unnamed -> null
    }
}
