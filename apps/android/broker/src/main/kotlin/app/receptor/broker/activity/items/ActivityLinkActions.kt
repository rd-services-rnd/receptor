package app.receptor.broker.activity.items

import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.ui.ownerDid
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import receptor.core.activity.ActivityLink
import receptor.core.activity.LinkEndCause
import receptor.core.audit.AuditAction
import receptor.core.files.LinkKind
import java.io.File

internal sealed interface ShownLink {
    data class Url(val url: String) : ShownLink
    data object Offline : ShownLink
    data object Ended : ShownLink
}

internal class ActivityLinkActions(private val app: BrokerApp) {
    suspend fun findUrl(link: ActivityLink): ShownLink = withContext(Dispatchers.IO) {
        val live = app.links.findLive(link.connectionId, link.id) ?: return@withContext ShownLink.Ended
        val address = app.shell.findFileLinkAddress() ?: return@withContext ShownLink.Offline
        ShownLink.Url(if (link.kind == LinkKind.Known.UPLOAD) address.buildUploadUrl(live.token) else address.buildDownloadUrl(live.token, File(live.path).name))
    }

    suspend fun end(link: ActivityLink): Boolean = withContext(Dispatchers.IO) {
        BrokerLog.catchAndRecordFailureRethrowingCancellation("File link not ended") {
            if (app.links.revoke(link.connectionId, link.id, LinkEndCause.OWNER) > 0) {
                app.auth.connection(link.connectionId)?.let { app.ownerDid(AuditAction.FILES_ENDED, it.name) }
            }
        }.isSuccess
    }
}
