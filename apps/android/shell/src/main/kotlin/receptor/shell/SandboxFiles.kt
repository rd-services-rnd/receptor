package receptor.shell

import java.io.File

class SandboxFiles(files: File, cache: File, home: File, tmp: File, private val appDataRoots: List<File> = listOf(files, cache)) {
    private val appRoot = files.parentFile!!.canonicalFile
    private val homeRoot = File(appRoot, home.relativeTo(files.parentFile!!).path).toPath()
    private val readableRoots = listOf(homeRoot, File(appRoot, tmp.relativeTo(files.parentFile!!).path).toPath())

    fun findReadable(path: String): File? {
        val real = File(path).canonicalFile
        return real.takeIf { readableRoots.any(real.toPath()::startsWith) && it.isFile && it.canRead() }
    }

    fun findWritable(path: String): File? {
        val asked = File(path)
        val name = asked.name.takeUnless { it.isEmpty() || it == CURRENT || it == PARENT } ?: return null
        val parent = asked.parentFile ?: return null
        val realParent = parent.canonicalFile
        if (!realParent.toPath().startsWith(homeRoot)) return null
        return File(realParent, name)
    }

    fun <T> createWritable(path: String, openExclusive: (File) -> T?): T? {
        val created = findWritable(path) ?: return null
        val parent = checkNotNull(created.parentFile)
        parent.mkdirs()
        if (parent.canonicalFile != parent || !parent.isDirectory) return null
        return openExclusive(created)
    }

    fun measure(): FileTrees.TreeSize =
        appDataRoots.fold(FileTrees.TreeSize.EMPTY) { total, root -> total + FileTrees.measureRestoringOwnerAccess(root.toPath()) }

    fun deleteAll() {
        appDataRoots.forEach { FileTrees.deleteContentsWithoutFollowingLinks(it.toPath()) }
    }

    private companion object {
        const val CURRENT = "."
        const val PARENT = ".."
    }
}
