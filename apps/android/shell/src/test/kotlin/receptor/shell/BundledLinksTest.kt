package receptor.shell

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BundledLinksTest {
    private val root: Path = Files.createTempDirectory("receptor-links")
    private val lib: Path = root.resolve("lib").createDirectories()
    private val bin: Path = root.resolve("bin")
    private val outside: Path = root.resolve("outside").createDirectories()
    private val targets = mapOf("receptor" to lib.resolve("libreceptor.so"), "curl" to lib.resolve("libcurl.so"))

    @AfterTest fun deleteRoot() {
        root.toFile().deleteRecursively()
    }

    private fun assertRestored() {
        assertEquals(setOf("receptor", "curl"), Files.list(bin).use { s -> s.map { it.fileName.toString() }.toList().toSet() })
        for ((name, target) in targets) {
            assertTrue(Files.isSymbolicLink(bin.resolve(name)))
            assertEquals(target, Files.readSymbolicLink(bin.resolve(name)))
        }
    }

    @Test fun anEmptyFolderGetsEveryLink() {
        BundledLinks.restore(bin, targets)
        assertRestored()
    }

    @Test fun aRepointedLinkIsPutBack() {
        BundledLinks.restore(bin, targets)
        Files.delete(bin.resolve("receptor"))
        Files.createSymbolicLink(bin.resolve("receptor"), lib.resolve("libbash.so"))
        BundledLinks.restore(bin, targets)
        assertRestored()
    }

    @Test fun aPlantedFileOrFolderIsReplacedAndExtrasAreRemoved() {
        bin.createDirectories()
        bin.resolve("receptor").writeText("planted")
        bin.resolve("curl").createDirectories().resolve("inside").writeText("planted")
        bin.resolve("notif").writeText("planted")
        BundledLinks.restore(bin, targets)
        assertRestored()
    }

    @Test fun aBinFolderReplacedByALinkIsRebuiltWithoutTouchingWhereItPointed() {
        outside.resolve("keep").writeText("owner data")
        Files.createSymbolicLink(bin, outside)
        BundledLinks.restore(bin, targets)
        assertFalse(Files.isSymbolicLink(bin))
        assertRestored()
        assertEquals("owner data", outside.resolve("keep").readText())
    }

    @Test fun aLinkedFolderInsideBinIsRemovedWithoutTouchingWhereItPointed() {
        outside.resolve("keep").writeText("owner data")
        bin.createDirectories()
        Files.createSymbolicLink(bin.resolve("extra"), outside)
        BundledLinks.restore(bin, targets)
        assertRestored()
        assertTrue(outside.resolve("keep").exists())
    }
}
