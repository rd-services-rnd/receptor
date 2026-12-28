package receptor.core.cli

import receptor.core.files.AppFolders
import receptor.core.files.FrontHome
import receptor.core.sandbox.SandboxSlot

object FileLinkTier {
    fun forShare(folders: AppFolders, path: String, connectionId: String, sandbox: SandboxSlot?): Tier =
        if (canOnlineCodeSendItAnyway(sandbox) && isInsideOwnStorage(folders, path, connectionId, sandbox)) Tier.READ else Tier.OUTBOUND

    fun forReceive(folders: AppFolders, path: String, connectionId: String, sandbox: SandboxSlot?): Tier =
        if (isInsideOwnStorage(folders, path, connectionId, sandbox)) Tier.READ else Tier.ACT

    private fun canOnlineCodeSendItAnyway(sandbox: SandboxSlot?): Boolean = sandbox?.hasInternet == true

    private fun isInsideOwnStorage(folders: AppFolders, path: String, connectionId: String, sandbox: SandboxSlot?): Boolean =
        if (sandbox == null) folders.isInsideFrontHome(path, FrontHome.parse(connectionId))
        else folders.isInsideOwnSandbox(path, sandbox)
}
