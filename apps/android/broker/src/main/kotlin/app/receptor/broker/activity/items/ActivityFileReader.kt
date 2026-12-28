package app.receptor.broker.activity.items

import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.phone.SharedContents
import app.receptor.broker.phone.findOwnSandbox
import receptor.core.activity.ActivityFilePlace
import receptor.core.activity.ActivityItem
import receptor.core.files.AppStorage
import receptor.core.files.FrontHome
import receptor.core.wire.FileReply
import java.io.File
import java.io.FileInputStream

internal class ActivityFileReader(private val app: BrokerApp) {
    private val contents = SharedContents(app)

    fun findAgentName(connectionId: String): String =
        app.auth.connection(connectionId)?.name ?: app.getString(R.string.feed_connection_gone)

    suspend fun read(item: ActivityItem.File, connectionId: String, withPicture: Boolean): ActivityItemReading {
        val place = ActivityFilePlace.build(item.path, app.appFolders)
        return when (val storage = app.appFolders.find(item.path)) {
            is AppStorage.Sandbox -> {
                val own = findOwnSandbox(app, connectionId)?.takeIf { it.slot == storage.slot }
                    ?: return ActivityItemReading.Missing(ActivityFileFacts.findLook(place.name), place.name)
                readInSandbox(item, place, FileReply.Sandbox(own.slot, own.id), connectionId, withPicture)
            }
            AppStorage.Front, AppStorage.Elsewhere -> readOnPhone(item, place, connectionId, withPicture)
        }
    }

    private suspend fun readOnPhone(item: ActivityItem.File, place: ActivityFilePlace, connectionId: String, withPicture: Boolean): ActivityItemReading {
        val look = ActivityFileFacts.findLook(place.name)
        val file = File(item.path).canonicalFile
        if (!file.exists() || !canReach(file, connectionId)) return ActivityItemReading.Missing(look, place.name)
        val isChanged = isChanged(item, sandbox = null)
        if (file.isDirectory) {
            val detail = ActivityFileFacts.buildFolderDetail(app, place, findAgentName(connectionId))
            return ActivityItemReading.Found(ActivityItemLook.FILE, place.name, detail, opening = null, isChanged)
        }
        val mimeType = ActivityFileFacts.findMimeType(place.name)
        return ActivityItemReading.Found(
            look, place.name, ActivityFileFacts.buildDetail(app, place, file.length(), findAgentName(connectionId)),
            opening = ActivityItemOpening.LocalFile(file, mimeType).takeIf { ActivityFileFacts.canOpen(place.name, mimeType) },
            isChanged = isChanged,
            picture = if (withPicture && look == ActivityItemLook.PHOTO) FileInputStream(file).use(ActivityFileFacts::findPicture) else null,
        )
    }

    private fun canReach(file: File, connectionId: String): Boolean = when (app.appFolders.find(file.path)) {
        AppStorage.Front -> FrontHome.find(connectionId)?.let { app.appFolders.isInsideFrontHome(file.path, it) } == true
        is AppStorage.Sandbox -> false
        AppStorage.Elsewhere -> AppStorage.isInsideSharedStorage(file.path)
    }

    private suspend fun readInSandbox(
        item: ActivityItem.File, place: ActivityFilePlace, sandbox: FileReply.Sandbox, connectionId: String, withPicture: Boolean,
    ): ActivityItemReading {
        val look = ActivityFileFacts.findLook(place.name)
        val opened = app.codeSandboxes.openFile(sandbox, item.path) ?: return ActivityItemReading.Unreadable(look, place.name)
        val picture = opened.input.use { if (withPicture && look == ActivityItemLook.PHOTO) (it as? FileInputStream)?.let(ActivityFileFacts::findPicture) else null }
        val mimeType = ActivityFileFacts.findMimeType(place.name)
        return ActivityItemReading.Found(
            look, place.name, ActivityFileFacts.buildDetail(app, place, opened.sizeBytes, findAgentName(connectionId)),
            opening = ActivityItemOpening.SandboxFile(sandbox, item.path, mimeType).takeIf { ActivityFileFacts.canOpen(place.name, mimeType) },
            isChanged = isChanged(item, sandbox),
            picture = picture,
        )
    }

    private suspend fun isChanged(item: ActivityItem.File, sandbox: FileReply.Sandbox?): Boolean =
        item.stamp != null && contents.findStamp(item.path, sandbox) != item.stamp
}
