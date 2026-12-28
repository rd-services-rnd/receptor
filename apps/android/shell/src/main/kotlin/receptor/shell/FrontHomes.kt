package receptor.shell

import receptor.core.FailureRecorder
import receptor.core.files.FrontHome
import receptor.core.runOrLetRecorderHandleFailure
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption

class FrontHomes(private val files: File) {
    private val root = File(files, FrontHome.ROOT)

    fun getFolders(home: FrontHome): ShellFolders {
        val folders = ShellFolders(File(files, home.home), File(files, home.tmp))
        val directories = listOf(root, File(files, home.directory), folders.home, folders.tmp)
        check(directories.none { Files.isSymbolicLink(it.toPath()) }) { "Front home path contains a symbolic link" }
        return folders
    }

    fun list(): Set<FrontHome> {
        if (!Files.isDirectory(root.toPath(), LinkOption.NOFOLLOW_LINKS)) return emptySet()
        return root.listFiles().orEmpty().mapNotNullTo(mutableSetOf()) { FrontHome.find(it.name) }
    }

    @Synchronized
    fun delete(home: FrontHome, recordFailure: FailureRecorder) {
        recordFailure.runOrLetRecorderHandleFailure("Front home deletion failed") {
            check(!Files.isSymbolicLink(root.toPath())) { "Front homes directory is a symbolic link" }
            FileTrees.deleteWithoutFollowingLinks(File(files, home.directory).toPath())
        }
    }

    fun deleteDisconnected(candidates: Set<FrontHome>, live: Set<FrontHome>, recordFailure: FailureRecorder) {
        (candidates - live).forEach { delete(it, recordFailure) }
    }
}
