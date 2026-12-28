package receptor.server.files

import receptor.server.TemporaryHomes
import receptor.core.files.FrontHome
import receptor.shell.FrontHomes
import kotlinx.coroutines.test.runTest
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

class ConfinedFileLinksTest : TemporaryHomes() {
    private val base: File = createTestFolder("receptor-uploads")
    private val frontHomes = FrontHomes(base)
    private val caller = FrontHome.parse("caller")
    private val home = frontHomes.getFolders(caller).home.apply { mkdirs() }
    private val outside = File(base, "shared_prefs").apply { mkdirs() }

    private class FixedLinks(private val dir: String, private val caller: FrontHome?) : FileLinks {
        val reported = mutableListOf<String>()
        override suspend fun peekShare(token: String) = SharedFile(File(dir, "x").absolutePath, frontHome = caller)
        override suspend fun claimShare(token: String) = SharedFile(File(dir, "x").absolutePath, frontHome = caller)
        override suspend fun peekUpload(token: String) = UploadTarget(dir, 10, frontHome = caller)
        override suspend fun claimUpload(token: String) = UploadTarget(dir, 10, frontHome = caller)
        override suspend fun uploaded(token: String, path: String, bytes: Long) { reported += path }
    }

    private fun confined(dir: File, caller: FrontHome? = this.caller) = ConfinedFileLinks(FixedLinks(dir.absolutePath, caller), frontHomes)

    @Test fun anUploadIntoTheHomeIsKept() = runTest {
        val inbox = File(home, "inbox")
        assertEquals(UploadTarget(inbox.absolutePath, 10, frontHome = caller), confined(inbox).claimUpload("t"))
        assertEquals(UploadTarget(inbox.absolutePath, 10, frontHome = caller), confined(inbox).peekUpload("t"))
    }

    @Test fun anUploadOutsideTheRootsOrThroughASymlinkOutIsRefused() = runTest {
        Files.createSymbolicLink(File(home, "prefs").toPath(), outside.toPath())
        assertEquals(null, confined(outside).claimUpload("t"))
        assertEquals(null, confined(File(home, "prefs")).claimUpload("t"))
        assertEquals(null, confined(File(home, "prefs")).peekUpload("t"))
    }

    @Test fun linksCannotReachAnotherConnectionsHomeOrItsSymlinks() = runTest {
        val other = frontHomes.getFolders(FrontHome.parse("other")).home.apply { mkdirs() }
        val alias = File(home, "alias")
        Files.createSymbolicLink(alias.toPath(), other.toPath())
        for (dir in listOf(other, alias)) {
            assertEquals(null, confined(dir).peekShare("t"))
            assertEquals(null, confined(dir).peekUpload("t"))
        }
        assertEquals(null, confined(home, caller = null).peekShare("t"))
    }

    @Test fun aLocalShareMustStayInTheFrontFileRoots() = runTest {
        assertEquals(null, confined(outside).peekShare("t"))
        assertEquals(null, confined(outside).claimShare("t"))
        assertEquals(SharedFile(File(home, "x").absolutePath, frontHome = caller), confined(home).peekShare("t"))
    }
}
