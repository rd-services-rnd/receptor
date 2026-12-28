package receptor.shell

import java.io.IOException
import java.nio.file.DirectoryStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.PosixFilePermission.OWNER_EXECUTE
import java.nio.file.attribute.PosixFilePermission.OWNER_READ
import java.nio.file.attribute.PosixFilePermission.OWNER_WRITE

object FileTrees {
    fun deleteWithoutFollowingLinks(path: Path) {
        if (!Files.exists(path, NOFOLLOW_LINKS)) return
        deleteContentsWithoutFollowingLinks(path)
        Files.deleteIfExists(path)
    }

    fun deleteContentsWithoutFollowingLinks(root: Path) {
        if (!Files.isDirectory(root, NOFOLLOW_LINKS)) return
        TreeDeletion(root).deleteContents()
    }

    data class TreeSize(val bytes: Long, val files: Long) {
        operator fun plus(other: TreeSize) = TreeSize(bytes + other.bytes, files + other.files)

        companion object {
            val EMPTY = TreeSize(0, 0)
        }
    }

    fun measureRestoringOwnerAccess(path: Path): TreeSize {
        var total = TreeSize.EMPTY
        if (!Files.isDirectory(path, NOFOLLOW_LINKS)) return total
        walkRestoringOwnerAccess(path, visitFile = { _, attrs ->
            if (attrs.isRegularFile) total += TreeSize(attrs.size(), 1)
        })
        return total
    }

    internal fun walkRestoringOwnerAccess(
        path: Path,
        visitFile: (Path, BasicFileAttributes) -> Unit,
        enterDirectory: (Path) -> Unit = {},
        leaveDirectory: (Path) -> Unit = {},
    ) {
        val attrs = readAttributesUnlessGone(path) ?: return
        if (!attrs.isDirectory) {
            visitFile(path, attrs)
            return
        }
        if (!restoreOwnerAccessUnlessGone(path)) return
        enterDirectory(path)
        val entries = openEntriesUnlessGone(path) ?: return
        entries.use { it.forEach { entry -> walkRestoringOwnerAccess(entry, visitFile, enterDirectory, leaveDirectory) } }
        leaveDirectory(path)
    }

    internal fun readAttributesUnlessGone(path: Path): BasicFileAttributes? = try {
        Files.readAttributes(path, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
    } catch (e: NoSuchFileException) {
        null
    }

    internal fun restoreOwnerAccessUnlessGone(dir: Path): Boolean = try {
        if (!Files.getPosixFilePermissions(dir, NOFOLLOW_LINKS).containsAll(ownerDirectoryPermissions)) {
            if (!Files.isDirectory(dir, NOFOLLOW_LINKS)) throw IOException("Sandbox directory changed during traversal")
            Files.setPosixFilePermissions(dir, ownerDirectoryPermissions)
        }
        true
    } catch (e: NoSuchFileException) {
        false
    }

    internal fun openEntriesUnlessGone(dir: Path): DirectoryStream<Path>? = try {
        Files.newDirectoryStream(dir)
    } catch (e: NoSuchFileException) {
        null
    }

    private val ownerDirectoryPermissions = setOf(OWNER_READ, OWNER_WRITE, OWNER_EXECUTE)
}
