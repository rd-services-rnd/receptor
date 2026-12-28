package receptor.core.activity

import receptor.core.files.AppFolders
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ActivityFilePlaceTest {
    private val folders = AppFolders { "/data/user/0/$it" }

    @Test fun `a file on the phone names the folder it is in`() {
        assertEquals(
            ActivityFilePlace("Lease 2027.pdf", ActivityFolder.Named("Documents")),
            ActivityFilePlace.build("/storage/emulated/0/Documents/Lease 2027.pdf", folders),
        )
    }

    @Test fun `a file at the top of storage has no folder name`() {
        assertEquals(ActivityFilePlace("a.txt", ActivityFolder.Unnamed), ActivityFilePlace.build("/storage/emulated/0/a.txt", folders))
    }

    @Test fun `a file inside Receptor or a sandbox is in the agent's folder`() {
        listOf("app.receptor.broker/files/agents/c1/home/a.txt", "app.receptor.sandbox.offline1/files/home/a.txt").forEach {
            assertEquals(ActivityFilePlace("a.txt", ActivityFolder.Agent), ActivityFilePlace.build("/data/user/0/$it", folders))
        }
    }

    @Test fun `a shared file names its folder only when it is inside one`() {
        assertEquals(ActivityFilePlace("a.txt", ActivityFolder.Unnamed), ActivityFilePlace.buildShared("shared/a.txt"))
        assertEquals(ActivityFilePlace("a.txt", ActivityFolder.Named("Notes")), ActivityFilePlace.buildShared("shared/Notes/a.txt"))
    }

    @Test fun `only a short plain ending counts as the kind of file`() {
        assertEquals("PDF", ActivityFilePlace.findKind("a.b.pdf"))
        listOf("README", "a.", "a.not a kind", "a.backup").forEach { assertNull(ActivityFilePlace.findKind(it), it) }
    }
}
