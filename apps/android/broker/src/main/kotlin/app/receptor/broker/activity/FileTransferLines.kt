package app.receptor.broker.activity

import app.receptor.broker.R
import app.receptor.broker.activity.ActivityFeed.Kind
import app.receptor.broker.activity.ActivityFeed.Line
import receptor.core.audit.AuditAction
import receptor.core.audit.AuditEntry
import receptor.core.changes.ItemText

internal object FileTransferLines {
    private val uploadDetail = Regex("""^(.*) \(\d+ bytes\)$""", RegexOption.DOT_MATCHES_ALL)

    fun find(entry: AuditEntry, who: String, getText: (Int, List<Any>) -> String): Line? = when (AuditAction.find(entry.action)) {
        AuditAction.FILES_DOWNLOAD -> buildLine(Kind.LEFT, entry, who, getText(R.string.feed_file_sent, listOf(findName(entry.detail))))
        AuditAction.FILES_UPLOAD -> {
            val path = uploadDetail.matchEntire(entry.detail)?.groupValues?.get(1) ?: entry.detail
            buildLine(Kind.ACTED, entry, who, getText(R.string.feed_file_received, listOf(findName(path))))
        }
        else -> null
    }

    private fun buildLine(kind: Kind, entry: AuditEntry, who: String, sentence: String) =
        Line(kind, entry.ts, entry.actor, who, sentence, seq = entry.seq, worthALook = kind == Kind.LEFT)

    private fun findName(path: String): String = ItemText.toShownLine(path.substringAfterLast('/'))
}
