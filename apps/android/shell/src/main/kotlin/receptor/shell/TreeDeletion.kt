package receptor.shell

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path

internal class TreeDeletion(private val root: Path) {
    private val broughtUp = ArrayDeque<Path>()
    private val rootBytes = countBytes(root)
    private var lastNumber = 0

    fun deleteContents() {
        deleteEntries(root)
        while (broughtUp.isNotEmpty()) {
            val dir = broughtUp.removeFirst()
            deleteEntries(dir)
            Files.deleteIfExists(dir)
        }
    }

    private fun deleteEntries(dir: Path) {
        if (!FileTrees.restoreOwnerAccessUnlessGone(dir)) return
        val entries = FileTrees.openEntriesUnlessGone(dir) ?: return
        entries.use { it.forEach(::delete) }
    }

    private fun delete(path: Path) {
        val attrs = FileTrees.readAttributesUnlessGone(path) ?: return
        if (attrs.isDirectory) {
            if (countBytes(path) - rootBytes > MAX_BYTES_BELOW_ROOT) return bringUpToRoot(path)
            deleteEntries(path)
        }
        Files.deleteIfExists(path)
    }

    private fun bringUpToRoot(dir: Path) {
        if (!FileTrees.restoreOwnerAccessUnlessGone(dir)) return
        broughtUp.addLast(Files.move(dir, findFreeName()))
    }

    private fun findFreeName(): Path =
        generateSequence { root.resolve("$BROUGHT_UP_PREFIX${++lastNumber}") }.first { !Files.exists(it, NOFOLLOW_LINKS) }

    private fun countBytes(path: Path) = path.toString().toByteArray().size

    private companion object {
        const val MAX_BYTES_BELOW_ROOT = 1024
        const val BROUGHT_UP_PREFIX = "deleting-"
    }
}
