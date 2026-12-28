package receptor.shell

import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission
import java.util.EnumSet
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SandboxFilesTest {
    private val root: File = Files.createTempDirectory("receptor-sandbox-files").toFile()
    private val dataDir = File(root, "data").apply { mkdirs() }
    private val files = File(dataDir, "files").apply { mkdirs() }
    private val cache = File(dataDir, "cache").apply { mkdirs() }
    private val home = File(files, "home").apply { mkdirs() }
    private val tmp = File(files, "tmp").apply { mkdirs() }
    private val outside = File(root, "outside").apply { mkdirs() }
    private val sharedMedia = File(root, "media/app.receptor.sandbox.online1").apply { mkdirs() }
    private val sandbox = SandboxFiles(files, cache, home, tmp, listOf(dataDir))
    private val sandboxWithSharedMedia = SandboxFiles(files, cache, home, tmp, listOf(dataDir, sharedMedia))

    private fun createWritable(path: String): File? =
        sandbox.createWritable(path) { file -> file.takeIf { it.createNewFile() } }

    @AfterTest fun deleteRoot() {
        restoreDirPermissions(root)
        root.deleteRecursively()
    }

    private fun restoreDirPermissions(dir: File) {
        if (!dir.exists() || Files.isSymbolicLink(dir.toPath())) return
        if (dir.isDirectory) {
            Files.setPosixFilePermissions(
                dir.toPath(),
                EnumSet.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE),
            )
            dir.listFiles()?.forEach(::restoreDirPermissions)
        }
    }

    @Test fun aFileInTheHomeOrTmpCanBeRead() {
        val inHome = File(home, "a.txt").apply { writeText("a") }
        val inTmp = File(tmp, "b.txt").apply { writeText("b") }
        assertEquals(inHome.canonicalFile, sandbox.findReadable(inHome.path))
        assertEquals(inTmp.canonicalFile, sandbox.findReadable(inTmp.path))
    }

    @Test fun aLinkOutOfTheHomeIsRefused() {
        val secret = File(outside, "secret").apply { writeText("s") }
        val link = File(home, "link")
        Files.createSymbolicLink(link.toPath(), secret.toPath())
        assertNull(sandbox.findReadable(link.path))
        assertNull(sandbox.findReadable(secret.path))
        assertNull(sandbox.findReadable(File(home, "../../outside/secret").path))
    }

    @Test fun aFolderOrAMissingFileIsRefused() {
        assertNull(sandbox.findReadable(home.path))
        assertNull(sandbox.findReadable(File(home, "missing").path))
    }

    @Test fun usageCountsTheFilesAndCacheWithoutFollowingLinks() {
        File(home, "a").writeBytes(ByteArray(100))
        File(cache, "b").writeBytes(ByteArray(20))
        File(outside, "big").writeBytes(ByteArray(5_000))
        Files.createSymbolicLink(File(home, "out").toPath(), outside.toPath())
        assertEquals(FileTrees.TreeSize(120, 2), sandbox.measure())
    }

    @Test fun deletingEverythingEmptiesTheDataRootButLeavesTheRootAndLinkTargets() {
        File(home, "a").writeText("a")
        File(cache, "b").writeText("b")
        File(dataDir, "sibling/c").apply { parentFile.mkdirs(); writeText("c") }
        val kept = File(outside, "kept").apply { writeText("k") }
        Files.createSymbolicLink(File(home, "out").toPath(), outside.toPath())
        sandbox.deleteAll()
        assertTrue(dataDir.exists())
        assertEquals(emptyList(), dataDir.listFiles().orEmpty().toList())
        assertFalse(files.exists())
        assertFalse(cache.exists())
        assertTrue(kept.exists())
    }

    @Test fun usageAndDeleteAllHandleSiblingFoldersSymlinksAndUnreadableDirs() {
        val sibling = File(dataDir, "sibling/nested").apply { mkdirs() }
        File(sibling, "a.bin").writeBytes(ByteArray(50))
        val readOnlyDir = File(home, "locked-ro").apply { mkdirs() }
        File(readOnlyDir, "b.bin").writeBytes(ByteArray(30))
        val noAccessDir = File(home, "locked-none").apply { mkdirs() }
        File(noAccessDir, "c.bin").writeBytes(ByteArray(40))
        File(outside, "big").writeBytes(ByteArray(5_000))
        Files.createSymbolicLink(File(dataDir, "sibling/out").toPath(), outside.toPath())
        Files.setPosixFilePermissions(
            readOnlyDir.toPath(),
            EnumSet.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_EXECUTE),
        )
        Files.setPosixFilePermissions(noAccessDir.toPath(), emptySet())

        assertEquals(FileTrees.TreeSize(120, 3), sandbox.measure())
        Files.setPosixFilePermissions(noAccessDir.toPath(), emptySet())
        Files.setPosixFilePermissions(readOnlyDir.toPath(), setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_EXECUTE))

        sandbox.deleteAll()
        assertTrue(dataDir.exists())
        assertEquals(emptyList(), dataDir.listFiles().orEmpty().toList())
        assertTrue(File(outside, "big").exists())
    }

    @Test fun usageCountsTheSharedMediaFolderAlongsideTheDataRoot() {
        File(home, "a").writeBytes(ByteArray(100))
        File(sharedMedia, "stash/b.bin").apply { parentFile.mkdirs() }.writeBytes(ByteArray(5_000))
        assertEquals(FileTrees.TreeSize(5_100, 2), sandboxWithSharedMedia.measure())
    }

    @Test fun deletingEverythingEmptiesTheSharedMediaFolderButKeepsIt() {
        File(home, "a").writeText("a")
        File(sharedMedia, "stash/b.bin").apply { parentFile.mkdirs() }.writeText("b")
        val kept = File(outside, "kept").apply { writeText("k") }
        Files.createSymbolicLink(File(sharedMedia, "out").toPath(), outside.toPath())
        sandboxWithSharedMedia.deleteAll()
        assertTrue(sharedMedia.isDirectory)
        assertEquals(emptyList(), sharedMedia.listFiles().orEmpty().toList())
        assertEquals(emptyList(), dataDir.listFiles().orEmpty().toList())
        assertTrue(kept.exists())
    }

    @Test fun aNewFileCanBeCreatedInTheHomeWithItsMissingFolders() {
        val created = createWritable(File(home, "inbox/photo.jpg").path)
        assertEquals(File(home, "inbox/photo.jpg").canonicalFile, created)
        assertTrue(created!!.isFile)
        assertNull(createWritable(File(tmp, "up.bin").path))
    }

    @Test fun aFileThatIsAlreadyThereIsNeverOpenedForWriting() {
        val existing = File(home, "notes.txt").apply { writeText("keep") }
        assertNull(createWritable(existing.path))
        assertEquals("keep", existing.readText())
        val secret = File(outside, "secret").apply { writeText("s") }
        Files.createSymbolicLink(File(home, "link").toPath(), secret.toPath())
        assertNull(createWritable(File(home, "link").path))
        assertEquals("s", secret.readText())
    }

    @Test fun aFileOutsideTheHomeIsNeverCreated() {
        assertNull(createWritable(File(outside, "a").path))
        assertNull(createWritable(File(home, "../../outside/b").path))
        assertNull(createWritable(File(files, "c").path))
        assertNull(createWritable(File(cache, "d").path))
        Files.createSymbolicLink(File(home, "out").toPath(), outside.toPath())
        assertNull(createWritable(File(home, "out/e").path))
        assertNull(createWritable(File(home, "out/new/f").path))
        assertEquals(emptyList(), outside.listFiles().orEmpty().toList())
    }

    @Test fun aFolderNameIsNotAFile() {
        assertNull(createWritable(home.path + "/.."))
        assertNull(createWritable(home.path + "/."))
    }
}
