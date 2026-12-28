package app.receptor.broker.remote

import app.receptor.broker.BrokerApp
import receptor.core.audit.AuditAction
import receptor.core.audit.AuditRateLimit

class HeldLinks internal constructor(
    private val isAgentPaused: (String) -> Boolean,
    private val findAgentName: (String) -> String?,
    private val recordRefusedDownloadAndPublish: (String) -> Unit,
    private val refusedDownloadsToRecord: AuditRateLimit,
) {
    constructor(app: BrokerApp) : this(
        isAgentPaused = app.agentPauses::isPaused,
        findAgentName = { id -> app.auth.connections().firstOrNull { it.id == id }?.name },
        recordRefusedDownloadAndPublish = { agentName ->
            app.audit.record("system", AuditAction.FILES_DOWNLOAD_HELD, agentName)
            app.changed()
        },
        refusedDownloadsToRecord = AuditRateLimit(REFUSED_DOWNLOADS_RECORDED_PER_MINUTE, MINUTE_MS, app.clock),
    )

    fun isHeld(link: Links.Link): Boolean = isAgentPaused(link.connectionId)

    fun recordRefusedDownload(link: Links.Link) {
        val agentName = findAgentName(link.connectionId) ?: return
        if (refusedDownloadsToRecord.admit()) recordRefusedDownloadAndPublish(agentName)
    }

    companion object {
        const val REFUSED_DOWNLOADS_RECORDED_PER_MINUTE = 10
        const val MINUTE_MS = 60_000L
    }
}
