package receptor.core.files

import receptor.core.sandbox.SandboxSlot
import kotlin.test.Test
import kotlin.test.assertEquals

class AppFoldersTest {
    private fun foldersOfUser(user: Int, installed: Set<String>? = null) =
        AppFolders { pkg -> "/data/user/$user/$pkg".takeIf { installed == null || pkg in installed } }

    private val user0 = foldersOfUser(0)
    private val user10 = foldersOfUser(10)

    @Test fun aPathIsInTheStorageOfTheAppWhosePrivateFolderHoldsIt() {
        assertEquals(AppStorage.Front, user0.find("/data/user/0/app.receptor.broker/files/home/a.txt"))
        assertEquals(AppStorage.Sandbox(SandboxSlot.ONLINE2), user0.find("/data/data/app.receptor.sandbox.online2/files/home/a.txt"))
        assertEquals(AppStorage.Sandbox(SandboxSlot.OFFLINE1), user0.find(user0.findSandboxHome(SandboxSlot.OFFLINE1) + "/x"))
    }

    @Test fun anotherUsersFoldersAreFoundWhereAndroidPutsThem() {
        assertEquals(AppStorage.Front, user10.find("/data/user/10/app.receptor.broker/files/agents/owner/home/a.txt"))
        assertEquals(AppStorage.Sandbox(SandboxSlot.OFFLINE1), user10.find("/data/user/10/app.receptor.sandbox.offline1/files/home/a.txt"))
        assertEquals("/data/user/10/app.receptor.sandbox.offline1/files/home", user10.findSandboxHome(SandboxSlot.OFFLINE1))
        assertEquals(true, user10.isInsideFrontHome("/data/user/10/app.receptor.broker/files/agents/owner/home/inbox", FrontHome.parse("owner")))
        assertEquals(true, user10.isInsideSandboxHome("/data/user/10/app.receptor.sandbox.offline1/files/home/inbox", SandboxSlot.OFFLINE1))
        assertEquals(true, user10.isInsideOwnSandbox("/data/user/10/app.receptor.sandbox.offline1/files/tmp/a", SandboxSlot.OFFLINE1))
    }

    @Test fun anotherUsersFoldersHaveNoDataDataAliasAndUserZeroIsElsewhere() {
        assertEquals(AppStorage.Elsewhere, user10.find("/data/data/app.receptor.broker/files/home/a.txt"))
        assertEquals(AppStorage.Elsewhere, user10.find("/data/user/0/app.receptor.sandbox.offline1/files/home/a.txt"))
        assertEquals(false, user10.isInsideFrontHome("/data/data/app.receptor.broker/files/agents/owner/home", FrontHome.parse("owner")))
        assertEquals(false, user10.isInsideSandboxHome("/data/user/0/app.receptor.sandbox.offline1/files/home", SandboxSlot.OFFLINE1))
    }

    @Test fun userZerosFoldersAreFoundUnderBothForms() {
        assertEquals(listOf("/data/user/0/app.x", "/data/data/app.x"), AppFolders.toRoots("/data/user/0/app.x"))
        assertEquals(listOf("/data/data/app.x", "/data/user/0/app.x"), AppFolders.toRoots("/data/data/app.x/"))
        assertEquals(listOf("/data/user/10/app.x"), AppFolders.toRoots("/data/user/10/app.x"))
        assertEquals(listOf("/mnt/expand/disk/user/0/app.x"), AppFolders.toRoots("/mnt/expand/disk/user/0/app.x"))
        val dataData = AppFolders { "/data/data/$it" }
        assertEquals(AppStorage.Front, dataData.find("/data/user/0/app.receptor.broker/files/home/a.txt"))
        assertEquals(AppStorage.Front, dataData.find("/data/data/app.receptor.broker/files/home/a.txt"))
    }

    @Test fun anAppThatIsNotInstalledHasNoFolders() {
        val frontOnly = foldersOfUser(0, installed = setOf("app.receptor.broker"))
        assertEquals(AppStorage.Elsewhere, frontOnly.find("/data/user/0/app.receptor.sandbox.offline1/files/home/a.txt"))
        assertEquals(null, frontOnly.findSandboxHome(SandboxSlot.OFFLINE1))
        assertEquals(false, frontOnly.isInsideSandboxHome("/data/user/0/app.receptor.sandbox.offline1/files/home", SandboxSlot.OFFLINE1))
        assertEquals(AppStorage.Front, frontOnly.find("/data/user/0/app.receptor.broker/files/home/a.txt"))
    }

    @Test fun aSimilarPackageNameOrSharedStorageIsElsewhere() {
        assertEquals(AppStorage.Elsewhere, user0.find("/data/user/0/app.receptor.sandbox.offline10/files/x"))
        assertEquals(AppStorage.Elsewhere, user0.find("/data/user/0/app.receptor.brokerx/files/x"))
        assertEquals(AppStorage.Elsewhere, user0.find("/sdcard/DCIM/a.jpg"))
    }

    @Test fun aSandboxHomeIsItsFilesHome() {
        assertEquals("/data/user/0/app.receptor.sandbox.offline1/files/home", user0.findSandboxHome(SandboxSlot.OFFLINE1))
    }

    @Test fun frontHomesIncludeTheDirectoryAndChildrenButExcludeSiblings() {
        for (root in listOf("/data/user/0", "/data/data")) {
            val base = "$root/app.receptor.broker/files/agents"
            val home = FrontHome.parse("owner")
            for (path in listOf("$base/owner/home", "$base/owner/home/note")) {
                assertEquals(true, user0.isInsideFrontHome(path, home))
            }
            for (path in listOf("$base/owner2/home/note", "$base/owner/tmp/note", "$base/owner/home2/note")) {
                assertEquals(false, user0.isInsideFrontHome(path, home))
            }
        }
    }

    @Test fun sandboxOwnershipAndHomeMembershipHaveDistinctBoundaries() {
        val slot = SandboxSlot.OFFLINE1
        val home = user0.findSandboxHome(slot)!!
        assertEquals(true, user0.isInsideSandboxHome(home, slot))
        assertEquals(true, user0.isInsideSandboxHome("$home/note", slot))
        assertEquals(false, user0.isInsideSandboxHome("${home}2/note", slot))
        val tmp = home.replace("/files/home", "/files/tmp")
        assertEquals(true, user0.isInsideOwnSandbox(tmp, slot))
        assertEquals(false, user0.isInsideSandboxHome(tmp, slot))
        assertEquals(false, user0.isInsideOwnSandbox(tmp, null))
        assertEquals(false, user0.isInsideOwnSandbox(tmp, SandboxSlot.OFFLINE2))
        assertEquals(false, user0.isInsideOwnSandbox(tmp.replace("offline1/", "offline11/"), slot))
    }

    @Test fun onlyTheAgentsOwnHomeInTheFrontAppIsItsHome() {
        val home = FrontHome.parse("owner")
        for (root in listOf("/data/user/0", "/data/data")) {
            val base = "$root/app.receptor.broker"
            assertEquals(AppStorage.Front, user0.find("$base/files/agents/owner/home/note.txt"))
            assertEquals(true, user0.isInsideFrontHome("$base/files/agents/owner/home", home))
            assertEquals(true, user0.isInsideFrontHome("$base/files/agents/owner/home/note.txt", home))
            assertEquals(false, user0.isInsideFrontHome("$base/files/agents/other/home/note.txt", home))
            assertEquals(AppStorage.Front, user0.find("$base/databases/broker.db"))
            assertEquals(false, user0.isInsideFrontHome("$base/databases/broker.db", home))
            assertEquals(false, user0.isInsideFrontHome("$base/shared_prefs/hosted.xml", home))
        }
        assertEquals(AppStorage.Elsewhere, user0.find("/data/user/0/app.receptor.runtime/files/agents/owner/home/note.txt"))
        assertEquals(false, user0.isInsideFrontHome("/data/user/0/app.receptor.runtime/files/agents/owner/home/note.txt", home))
    }
}
