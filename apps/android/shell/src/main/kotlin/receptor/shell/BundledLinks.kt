package receptor.shell

import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption

object BundledLinks {
    fun restore(binDir: Path, targets: Map<String, Path>) {
        if (!Files.isDirectory(binDir, LinkOption.NOFOLLOW_LINKS)) {
            FileTrees.deleteWithoutFollowingLinks(binDir)
            Files.createDirectories(binDir)
        }
        Files.list(binDir).use { entries ->
            entries.filter { it.fileName.toString() !in targets }.forEach(FileTrees::deleteWithoutFollowingLinks)
        }
        for ((name, target) in targets) {
            val link = binDir.resolve(name)
            if (isLinkTo(link, target)) continue
            val fresh = binDir.resolve(".$name.new")
            FileTrees.deleteWithoutFollowingLinks(fresh)
            Files.createSymbolicLink(fresh, target)
            if (Files.isDirectory(link, LinkOption.NOFOLLOW_LINKS)) FileTrees.deleteWithoutFollowingLinks(link)
            Files.move(fresh, link, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun isLinkTo(link: Path, target: Path): Boolean =
        Files.isSymbolicLink(link) && Files.readSymbolicLink(link) == target
}
