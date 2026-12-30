package app.receptor.broker.activity

import app.receptor.broker.StringsXml
import receptor.core.shared.SharedItem
import kotlin.test.Test
import kotlin.test.assertEquals

class SharedFileLinesTest {
    private val folder = SharedItem("f1", "Camera", isFolder = true, uri = "content://camera", connectionIds = emptyList())
    private val file = SharedItem("f2", "Lease: 2027.pdf", isFolder = false, uri = "content://lease", connectionIds = emptyList())

    private fun text(id: Int, args: List<Any>): String = StringsXml.getText(id).format(*args.toTypedArray())

    private fun lines(detail: String) = listOf(true, false).map { SharedFileLines.toItemLine(it, detail, ::text) }

    @Test fun aFolderSharedWithAnAgentIsCalledAFolder() {
        assertEquals(
            listOf("Shared the Camera folder with Claude", "Stopped sharing the Camera folder with Claude"),
            lines(folder.buildAuditDetail("Claude")),
        )
        assertEquals(
            listOf("Added the Camera folder", "Removed the Camera folder"),
            lines(folder.buildAuditDetail(SharedItem.PHONE_SCOPE)),
        )
    }

    @Test fun aFileKeepsItsNameAlone() {
        assertEquals(
            listOf("Shared Lease 2027.pdf with Claude", "Stopped sharing Lease 2027.pdf with Claude"),
            lines(file.buildAuditDetail("Claude")),
        )
        assertEquals(listOf("Added Lease 2027.pdf", "Removed Lease 2027.pdf"), lines(file.buildAuditDetail(SharedItem.PHONE_SCOPE)))
    }

    @Test fun accessNobodyHasCollectedYetIsApprovedNotShared() {
        assertEquals("Approved sharing the Camera folder with Claude", SharedFileLines.toApprovedLine(folder.buildAuditDetail("Claude"), ::text))
        assertEquals("Approved sharing Lease 2027.pdf with Claude", SharedFileLines.toApprovedLine(file.buildAuditDetail("Claude"), ::text))
    }

    @Test fun anEntryWithoutTheFolderMarkStillReads() {
        assertEquals(listOf("Shared Camera with Claude", "Stopped sharing Camera with Claude"), lines("Claude: Camera"))
    }
}
