package receptor.shell

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.attribute.PosixFilePermission
import java.util.EnumSet
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HomeArchiveTest {
    private val root: File = Files.createTempDirectory("receptor-home-archive").toFile()
    private val from = File(root, "from/home").apply { mkdirs() }
    private val to = File(root, "to/home").apply { mkdirs() }
    private val outside = File(root, "outside").apply { mkdirs() }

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

    private fun export(home: File): ByteArray = ByteArrayOutputStream().also { HomeArchive(home).write(it) }.toByteArray()

    private fun import(bytes: ByteArray) = HomeArchive(to).read(ByteArrayInputStream(bytes))

    @Test fun aHomeMovesWithItsFoldersFilesLinksLongNamesAndExecutableBit() {
        File(from, "bin").mkdirs()
        File(from, "notes/today.txt").apply { parentFile.mkdirs(); writeText("hello") }
        File(from, "empty").mkdirs()
        File(from, "zero").createNewFile()
        File(from, "bin/tool.sh").apply { writeText("#!/bin/sh\necho hi\n"); setExecutable(true, true) }
        val big = ByteArray(70_000) { (it % 251).toByte() }
        File(from, "data.bin").writeBytes(big)
        val longName = "a".repeat(60) + "/" + "b".repeat(70) + "/" + "c".repeat(80) + ".txt"
        File(from, longName).apply { parentFile.mkdirs(); writeText("long") }
        Files.createSymbolicLink(File(from, "notes/link").toPath(), File("today.txt").toPath())
        File(to, "bin").mkdirs()

        import(export(from))

        assertEquals("hello", File(to, "notes/today.txt").readText())
        assertTrue(File(to, "empty").isDirectory)
        assertEquals(0, File(to, "zero").length())
        assertTrue(File(to, "bin/tool.sh").canExecute())
        assertFalse(File(to, "notes/today.txt").canExecute())
        assertContentEquals(big, File(to, "data.bin").readBytes())
        assertEquals("long", File(to, longName).readText())
        assertEquals("today.txt", Files.readSymbolicLink(File(to, "notes/link").toPath()).toString())
        assertEquals("hello", File(to, "notes/link").readText())
    }

    @Test fun anEntryThatClimbsOutOfTheHomeIsRefused() {
        for (name in listOf("../escape", "/abs", "a/../../escape", "./x", "a//b")) {
            assertFailsWith<IOException>(name) { import(buildTar(TarHeader(name, TarHeader.Type.FILE, 1, 420, "") to byteArrayOf(1))) }
        }
        assertFalse(File(root, "to/escape").exists())
        assertFalse(File(root, "escape").exists())
    }

    @Test fun aFileCannotBeWrittenThroughALinkInTheArchive() {
        val tar = buildTar(
            TarHeader("out", TarHeader.Type.LINK, 0, 420, outside.path) to ByteArray(0),
            TarHeader("out/planted", TarHeader.Type.FILE, 1, 420, "") to byteArrayOf(1),
        )
        assertFailsWith<IOException> { import(tar) }
        assertFalse(File(outside, "planted").exists())
    }

    @Test fun aFileCannotBeWrittenThroughALinkAlreadyInTheHome() {
        Files.createSymbolicLink(File(to, "out").toPath(), outside.toPath())
        assertFailsWith<IOException> { import(buildTar(TarHeader("out/planted", TarHeader.Type.FILE, 1, 420, "") to byteArrayOf(1))) }
        assertFailsWith<IOException> { import(buildTar(TarHeader("out", TarHeader.Type.FILE, 1, 420, "") to byteArrayOf(1))) }
        assertFalse(File(outside, "planted").exists())
        assertTrue(Files.isSymbolicLink(File(to, "out").toPath()))
    }

    @Test fun aLinkCannotBePlacedUnderAnotherLink() {
        val tar = buildTar(
            TarHeader("out", TarHeader.Type.LINK, 0, 420, outside.path) to ByteArray(0),
            TarHeader("out/inner", TarHeader.Type.LINK, 0, 420, "/") to ByteArray(0),
        )
        assertFailsWith<IOException> { import(tar) }
        assertFalse(Files.exists(File(outside, "inner").toPath(), NOFOLLOW_LINKS))
    }

    @Test fun anExistingFileIsNeverOverwritten() {
        File(to, "kept.txt").writeText("mine")
        assertFailsWith<IOException> { import(buildTar(TarHeader("kept.txt", TarHeader.Type.FILE, 1, 420, "") to byteArrayOf(1))) }
        assertEquals("mine", File(to, "kept.txt").readText())
    }

    @Test fun aDamagedOrCutStreamIsRefused() {
        File(from, "a.txt").writeText("a")
        val whole = export(from)
        assertFailsWith<IOException> { HomeArchive(File(root, "cut").apply { mkdirs() }).read(ByteArrayInputStream(whole.copyOf(700))) }
        val damaged = whole.copyOf().also { it[10] = (it[10] + 1).toByte() }
        assertFailsWith<IOException> { import(damaged) }
    }

    @Test fun aLongNameAndLinkTargetWithNewlinesRoundTripThroughPaxHeaders() {
        val longWithNewline = "a".repeat(60) + "/ångström\nline2/" + "b".repeat(60) + ".txt"
        val longTargetWithNewline = "target\n" + "c".repeat(100)
        File(from, longWithNewline).apply { parentFile.mkdirs(); writeText("newline-content") }
        Files.createSymbolicLink(File(from, "nl-link").toPath(), File(longTargetWithNewline).toPath())

        import(export(from))

        assertEquals("newline-content", File(to, longWithNewline).readText())
        assertEquals(longTargetWithNewline, Files.readSymbolicLink(File(to, "nl-link").toPath()).toString())
    }

    @Test fun anUnreadableFolderInTheHomeStillExports() {
        val locked = File(from, "locked").apply { mkdirs() }
        File(locked, "secret.txt").writeText("inside")
        Files.setPosixFilePermissions(locked.toPath(), emptySet())

        import(export(from))

        assertEquals("inside", File(to, "locked/secret.txt").readText())
    }

    private fun buildTar(vararg entries: Pair<TarHeader, ByteArray>): ByteArray = ByteArrayOutputStream().also { out ->
        entries.forEach { (header, bytes) ->
            out.write(header.toBlock())
            out.write(bytes)
            out.write(ByteArray(TarHeader.countPadding(bytes.size.toLong())))
        }
        out.write(ByteArray(TarHeader.BLOCK_BYTES * 2))
    }.toByteArray()

    @Test fun aLinkedDestinationRootIsRefusedBeforeImport() {
        from.resolve("entry").writeText("inside")
        Files.delete(to.toPath())
        Files.createSymbolicLink(to.toPath(), outside.toPath())
        assertFailsWith<IOException> { import(export(from)) }
        assertFalse(outside.resolve("entry").exists())
    }
}
