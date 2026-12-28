package receptor.shell

import receptor.core.files.PathKind
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FileRootsTest {
    private val base: File = Files.createTempDirectory("receptor-file-roots-test").toFile()
    private val home = File(base, "home").apply { mkdirs() }
    private val tmp = File(base, "tmp").apply { mkdirs() }
    private val outside = File(base, "shared_prefs").apply { mkdirs() }
    private val roots = FileRoots(home, tmp)

    @AfterTest fun deleteBase() {
        base.walkBottomUp().forEach {
            if (it.isDirectory) it.setReadable(true, true).also { _ -> it.setExecutable(true, true) }
        }
        base.deleteRecursively()
    }

    @Test fun followsSymlinksAndDotDotLikeTheCli() {
        File(outside, "runtime.xml").writeText("secret")
        Files.createSymbolicLink(File(home, "prefs").toPath(), outside.toPath())
        Files.createSymbolicLink(File(home, "link.xml").toPath(), File(outside, "runtime.xml").toPath())
        Files.createSymbolicLink(File(home, "dangling").toPath(), File(outside, "missing").toPath())
        File(home, "notes").mkdirs()

        assertTrue(roots.contains(File(home, "notes/a.txt")))
        assertTrue(roots.contains(File(home, "new/deeper/b.txt")))
        assertTrue(roots.contains(File(tmp, "c.txt")))
        assertTrue(roots.contains(File("/storage/emulated/0/Download/a.pdf")))
        assertTrue(roots.contains(File("/sdcard/Download/a.pdf")))

        assertFalse(roots.contains(File(outside, "runtime.xml")))
        assertFalse(roots.contains(File(home, "prefs/runtime.xml")))
        assertFalse(roots.contains(File(home, "link.xml")))
        assertFalse(roots.contains(File(home, "dangling")))
        assertFalse(roots.contains(File("${home.path}/prefs/../x")))
        assertFalse(roots.contains(File("${home.path}/../shared_prefs/runtime.xml")))
        assertFalse(roots.contains(File("/storageX/a")))

        assertNotNull(roots.findInside(FileRoots.resolvePath("notes/a.txt", home)))
        assertNotNull(roots.findInside(FileRoots.resolvePath("~/notes/a.txt", home)))
        assertNull(roots.findInside(FileRoots.resolvePath("../shared_prefs/runtime.xml", home)))
        assertNull(roots.findInside(FileRoots.resolvePath("~/prefs/runtime.xml", home)))
    }

    @Test fun outsideMessageMatchesTheCliWording() {
        assertEquals(
            "/etc/hosts is outside your home, your tmp folder and shared storage",
            FileRoots.outsideMessage("/etc/hosts"),
        )
    }

    @Test fun readPathKindClassifiesFilesFoldersMissingLinksAndOutsideRoots() {
        val file = File(home, "report.pdf").apply { writeText("x") }
        val folder = File(home, "photos").apply { mkdirs() }
        val outsideFile = File(outside, "secret.txt").apply { writeText("x") }
        val linkToFile = File(home, "link-to-file").also { Files.createSymbolicLink(it.toPath(), file.toPath()) }
        val linkToFolder = File(home, "link-to-folder").also { Files.createSymbolicLink(it.toPath(), folder.toPath()) }
        val danglingLink = File(home, "dangling").also { Files.createSymbolicLink(it.toPath(), File(home, "gone").toPath()) }
        val loopA = File(home, "loop-a")
        val loopB = File(home, "loop-b")
        Files.createSymbolicLink(loopA.toPath(), loopB.toPath())
        Files.createSymbolicLink(loopB.toPath(), loopA.toPath())

        val failures = mutableListOf<String>()
        assertEquals(PathKind.FILE, roots.readPathKind(file.absolutePath, failures::add))
        assertEquals(PathKind.FOLDER, roots.readPathKind(folder.absolutePath, failures::add))
        assertEquals(PathKind.MISSING, roots.readPathKind(File(home, "gone").absolutePath, failures::add))
        assertEquals(PathKind.MISSING, roots.readPathKind(File(file, "inside").absolutePath, failures::add))
        assertEquals(PathKind.FILE, roots.readPathKind(linkToFile.absolutePath, failures::add))
        assertEquals(PathKind.FOLDER, roots.readPathKind(linkToFolder.absolutePath, failures::add))
        assertEquals(PathKind.MISSING, roots.readPathKind(danglingLink.absolutePath, failures::add))
        assertEquals(PathKind.MISSING, roots.readPathKind(loopA.absolutePath, failures::add))
        assertEquals(PathKind.MISSING, roots.readPathKind("", failures::add))
        assertEquals(PathKind.MISSING, roots.readPathKind("report.pdf", failures::add))
        assertEquals(PathKind.MISSING, roots.readPathKind(outsideFile.absolutePath, failures::add))
        assertEquals(emptyList(), failures)
    }

    @Test fun readPathKindReturnsOtherForUnsearchableDirectory() {
        if (System.getProperty("user.name") == "root") return
        val locked = File(home, "locked").apply { mkdirs() }
        val secret = File(locked, "secret.txt").apply { writeText("x") }
        Files.setPosixFilePermissions(locked.toPath(), PosixFilePermissions.fromString("---------"))
        val failures = mutableListOf<String>()
        try {
            assertEquals(PathKind.OTHER, roots.readPathKind(secret.absolutePath, failures::add))
            assertEquals(listOf("Path kind read failed"), failures)
        } finally {
            Files.setPosixFilePermissions(locked.toPath(), PosixFilePermissions.fromString("rwx------"))
        }
    }
}
