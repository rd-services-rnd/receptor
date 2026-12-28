package receptor.shell

import receptor.core.files.FrontHome
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FrontHomesTest {
    @Test fun aSymbolicLinkCannotStandInForAHome() {
        val dir = Files.createTempDirectory("front-homes").toFile()
        try {
            val homes = FrontHomes(dir)
            val first = FrontHome.parse("first")
            val folders = homes.getFolders(first)
            val other = homes.getFolders(FrontHome.parse("other")).home.apply { mkdirs() }
            folders.home.parentFile.mkdirs()
            Files.createSymbolicLink(folders.home.toPath(), other.toPath())

            assertFailsWith<IllegalStateException> { homes.getFolders(first) }
            homes.delete(first, ::error)
            assertTrue(other.isDirectory)
        } finally {
            FileTrees.deleteWithoutFollowingLinks(dir.toPath())
        }
    }

    @Test fun deletingAConnectionRemovesItsHomeAndTmpWithoutFollowingLinks() {
        val dir = Files.createTempDirectory("front-homes").toFile()
        try {
            val homes = FrontHomes(dir)
            val deleted = FrontHome.parse("deleted")
            val live = FrontHome.parse("live")
            val removedFolders = homes.getFolders(deleted)
            removedFolders.home.mkdirs()
            removedFolders.tmp.mkdirs()
            File(removedFolders.tmp, "input").writeText("private")
            val kept = homes.getFolders(live).home.apply { mkdirs() }
            Files.createSymbolicLink(File(removedFolders.home, "alias").toPath(), kept.toPath())

            homes.deleteDisconnected(homes.list(), setOf(live), ::error)

            assertFalse(File(dir, deleted.directory).exists())
            assertTrue(kept.isDirectory)
            homes.delete(deleted, ::error)
        } finally {
            FileTrees.deleteWithoutFollowingLinks(dir.toPath())
        }
    }
}
