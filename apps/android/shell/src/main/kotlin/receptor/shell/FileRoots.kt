package receptor.shell

import receptor.core.FailureRecorder
import receptor.core.files.PathKind
import receptor.core.wire.Wire
import java.io.File
import java.io.IOException
import java.nio.file.FileSystemException
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes

class FileRoots private constructor(directories: List<File>) {
    constructor(home: File, tmp: File) : this(listOf(home, tmp) + sharedDirectories)

    private val roots = directories.mapNotNull(::resolveRealPathRefusingBrokenSymlinks)

    fun findInside(file: File): File? {
        val real = resolveRealPathRefusingBrokenSymlinks(file) ?: return null
        return real.toFile().takeIf { roots.any(real::startsWith) }
    }

    fun contains(file: File): Boolean = findInside(file) != null

    fun readPathKind(path: String, recordFailure: FailureRecorder): PathKind {
        if (!path.startsWith(File.separator)) return PathKind.MISSING
        val inside = findInside(File(path)) ?: return PathKind.MISSING
        return readLocalPathKind(inside, recordFailure)
    }

    companion object {
        private val sharedDirectories = listOf(File(Wire.SHARED_STORAGE), File(Wire.SHARED_STORAGE_LINK))

        fun forHome(home: File) = FileRoots(listOf(home))

        fun forSharedStorage() = FileRoots(sharedDirectories)

        fun resolvePath(path: String, home: File, cwd: File = home): File = when {
            path.startsWith("~/") -> File(home, path.substring(2))
            path.startsWith(File.separator) -> File(path)
            else -> File(cwd, path)
        }

        fun outsideMessage(path: String): String = "$path is outside your home, your tmp folder and shared storage"

        fun readLocalPathKind(file: File, recordFailure: FailureRecorder): PathKind {
            if (!file.isAbsolute) return PathKind.MISSING
            val path = file.toPath()
            return try {
                val attrs = Files.readAttributes(path, BasicFileAttributes::class.java)
                when {
                    attrs.isRegularFile -> PathKind.FILE
                    attrs.isDirectory -> PathKind.FOLDER
                    else -> PathKind.OTHER
                }
            } catch (_: NoSuchFileException) {
                PathKind.MISSING
            } catch (_: FileSystemException) {
                if (hasNonDirectoryAncestor(path)) PathKind.MISSING
                else {
                    recordFailure("Path kind read failed")
                    PathKind.OTHER
                }
            } catch (_: IOException) {
                recordFailure("Path kind read failed")
                PathKind.OTHER
            }
        }

        private fun hasNonDirectoryAncestor(path: Path): Boolean {
            var ancestor = path.parent
            while (ancestor != null) {
                if (Files.exists(ancestor)) return !Files.isDirectory(ancestor)
                ancestor = ancestor.parent
            }
            return false
        }

        private fun resolveRealPathRefusingBrokenSymlinks(file: File): Path? {
            var real = Path.of(File.separator)
            for (element in file.absolutePath.split(File.separatorChar)) {
                when (element) {
                    "", "." -> continue
                    ".." -> {
                        real = real.parent ?: real
                        continue
                    }
                }
                var next = real.resolve(element)
                if (Files.isSymbolicLink(next)) {
                    next = try {
                        next.toRealPath()
                    } catch (_: IOException) {
                        return null
                    }
                }
                real = next
            }
            return real
        }
    }
}
