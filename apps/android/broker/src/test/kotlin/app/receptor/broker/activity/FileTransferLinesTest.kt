package app.receptor.broker.activity

import app.receptor.broker.R
import app.receptor.broker.activity.ActivityFeed.Kind
import receptor.core.audit.AuditAction
import receptor.core.audit.AuditEntry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FileTransferLinesTest {
    private fun find(action: AuditAction, detail: String) =
        FileTransferLines.find(AuditEntry(4, 9, "c1", action.key, detail, "ok", "", ""), "Agent") { id, args -> "$id $args" }

    @Test fun `a download says which file was sent and needs a look`() {
        val line = find(AuditAction.FILES_DOWNLOAD, "/storage/emulated/0/Documents/Lease 2027.pdf")
        assertEquals("${R.string.feed_file_sent} [Lease 2027.pdf]", line?.sentence)
        assertEquals(listOf<Any?>(Kind.LEFT, 4L, true), listOf(line?.kind, line?.seq, line?.worthALook))
    }

    @Test fun `an upload says which file arrived without its folder or size`() {
        assertEquals("${R.string.feed_file_received} [a (1).txt]", find(AuditAction.FILES_UPLOAD, "/x/a (1).txt (12 bytes)")?.sentence)
    }

    @Test fun `other actions have no transfer line`() = assertNull(find(AuditAction.CMD, "{}"))
}
