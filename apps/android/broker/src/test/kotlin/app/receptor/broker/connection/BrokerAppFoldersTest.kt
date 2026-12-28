package app.receptor.broker.connection

import app.receptor.broker.phone.FilesShare
import app.receptor.broker.remote.Links
import app.receptor.broker.PathIo
import kotlinx.coroutines.runBlocking
import receptor.core.Exit
import receptor.core.cli.Caller
import receptor.core.cli.CommandRegistry
import receptor.core.cli.Gate
import receptor.core.files.AppFolders
import receptor.core.files.AppStorage
import receptor.core.files.FileLinkAddress
import receptor.core.files.FrontHome
import receptor.core.files.LinkKind
import receptor.core.files.PathKind
import receptor.core.wire.Wire
import receptor.shell.FrontHomes
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BrokerAppFoldersTest {
    private val base: File = Files.createTempDirectory("receptor-broker-folders-test").toFile()
    private val brokerDataDir = File(base, Wire.BROKER_PACKAGE).apply { mkdirs() }
    private val brokerFilesDir = File(brokerDataDir, "files").apply { mkdirs() }

    @AfterTest fun deleteBase() {
        base.deleteRecursively()
    }

    @Test fun appFoldersRecognisesBrokerOwnedFrontHomesAndSharesOnlyInsideOwnHome() = runBlocking {
        val folders = AppFolders { pkg -> brokerDataDir.absolutePath.takeIf { pkg == Wire.BROKER_PACKAGE } }
        val frontHomes = FrontHomes(brokerFilesDir)
        val ownerHome = FrontHome.parse("conn1")
        val siblingHome = FrontHome.parse("conn2")
        val ownerFile = File(frontHomes.getFolders(ownerHome).home, "note.txt").apply {
            parentFile?.mkdirs()
            writeText("hello")
        }
        val siblingFile = File(frontHomes.getFolders(siblingHome).home, "secret.txt").apply {
            parentFile?.mkdirs()
            writeText("nope")
        }
        val brokerDb = File(brokerDataDir, "databases/broker.db").apply {
            parentFile?.mkdirs()
            writeText("db")
        }

        assertEquals(AppStorage.Front, folders.find(ownerFile.absolutePath))
        assertTrue(folders.isInsideFrontHome(ownerFile.absolutePath, ownerHome))
        assertFalse(folders.isInsideFrontHome(siblingFile.absolutePath, ownerHome))
        assertEquals(AppStorage.Front, folders.find(brokerDb.absolutePath))
        assertFalse(folders.isInsideFrontHome(brokerDb.absolutePath, ownerHome))

        val links = mutableListOf<Links.Link>()
        val share = FilesShare(
            folders = folders,
            findOwnSandbox = { null },
            getAddress = { FileLinkAddress.Direct("http://127.0.0.1:8977") },
            createLink = { path, isSandbox, ttlMs, isOnce, connectionId, _, _ ->
                Links.Link("tok1234567890abcdef", LinkKind.Known.SHARE, path, isSandbox, ttlMs, isOnce, false, 0, connectionId, 0)
                    .also { links += it }
            },
        )
        val registry = CommandRegistry({}, Gate { null }).apply { add(share) }
        val caller = Caller("conn1", "Claude", "grant")
        val kinds = mapOf(
            ownerFile.absolutePath to PathKind.FILE,
            siblingFile.absolutePath to PathKind.FILE,
            brokerDb.absolutePath to PathKind.FILE,
        )

        val shared = PathIo(kinds)
        assertEquals(Exit.OK, registry.dispatch(listOf("files", "share", ownerFile.absolutePath), caller, shared))
        assertEquals(1, links.size)
        assertTrue(shared.out.toString().contains("/f/tok1234567890abcdef/note.txt"))

        val sibling = PathIo(kinds)
        assertEquals(Exit.FAILED, registry.dispatch(listOf("files", "share", siblingFile.absolutePath), caller, sibling))
        assertEquals(1, links.size)

        val privateBroker = PathIo(kinds)
        assertEquals(Exit.FAILED, registry.dispatch(listOf("files", "share", brokerDb.absolutePath), caller, privateBroker))
        assertEquals(1, links.size)
    }

    @Test fun frontHomesDeletesDisconnectedBrokerOwnedHomesAndKeepsLiveOnes() {
        val frontHomes = FrontHomes(brokerFilesDir)
        val kept = FrontHome.parse("conn1")
        val dropped = FrontHome.parse("conn2")
        val keptFile = File(frontHomes.getFolders(kept).home, "keep.txt").apply {
            parentFile?.mkdirs()
            writeText("keep")
        }
        val droppedFile = File(frontHomes.getFolders(dropped).home, "drop.txt").apply {
            parentFile?.mkdirs()
            writeText("drop")
        }

        val candidates = frontHomes.list()
        assertEquals(setOf(kept, dropped), candidates)
        val failures = mutableListOf<String>()
        frontHomes.deleteDisconnected(candidates, live = setOf(kept), recordFailure = failures::add)

        assertEquals(emptyList(), failures)
        assertTrue(keptFile.exists())
        assertFalse(droppedFile.exists())
        assertEquals(setOf(kept), frontHomes.list())
    }
}
