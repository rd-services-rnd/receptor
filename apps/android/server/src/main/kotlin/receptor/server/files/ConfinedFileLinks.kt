package receptor.server.files

import receptor.core.files.FrontHome
import receptor.shell.FileRoots
import receptor.shell.FrontHomes
import java.io.File

class ConfinedFileLinks(private val links: FileLinks, private val frontHomes: FrontHomes) : FileLinks by links {
    private val sharedRoots = FileRoots.forSharedStorage()

    override suspend fun peekShare(token: String): SharedFile? =
        links.peekShare(token)?.let(::findConfinedShare)

    override suspend fun claimShare(token: String): SharedFile? =
        links.claimShare(token)?.let(::findConfinedShare)

    override suspend fun peekUpload(token: String): UploadTarget? = links.peekUpload(token)?.let(::findConfinedUpload)

    override suspend fun claimUpload(token: String): UploadTarget? = links.claimUpload(token)?.let(::findConfinedUpload)

    private fun findConfinedShare(share: SharedFile): SharedFile? =
        if (share.sandbox != null) share else findInsideRoots(share.path, share.frontHome)?.let { share.copy(path = it.path) }

    private fun findConfinedUpload(target: UploadTarget): UploadTarget? =
        if (target.sandbox != null) target else findInsideRoots(target.dir, target.frontHome)?.let { target.copy(dir = it.path) }

    private fun findInsideRoots(path: String, home: FrontHome?): File? {
        val roots = home?.let { FileRoots.forHome(frontHomes.getFolders(it).home) } ?: sharedRoots
        return roots.findInside(File(path))
    }
}
