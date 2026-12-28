package app.receptor.broker.connection

import app.receptor.broker.BrokerApp
import app.receptor.broker.remote.Links
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import receptor.core.files.AppFolders
import receptor.core.files.FrontHome
import receptor.core.files.LinkKind
import receptor.core.wire.BrokerRequest
import receptor.core.wire.FileReply
import receptor.core.wire.Peer
import receptor.core.wire.PeerApp
import receptor.core.wire.PeerInstance
import receptor.core.wire.RuntimeInstance
import receptor.core.wire.Wire
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class BrokerRpcLinksTest {
    private var isHeld = false
    private val links = mutableMapOf<String, Links.Link>()
    private val refusedPaths = mutableListOf<String>()
    private val downloads = mutableListOf<Pair<String, String>>()
    private val contentStamps = mutableMapOf<String, String>()
    private val rpc = BrokerRpc(
        app = BrokerApp(),
        front = PeerInstance(Peer(PeerApp.Front, 10_200), RuntimeInstance.parse("local1")),
        linkPorts = BrokerRpc.LinkServePorts(
            open = { token, kind, _, canServe -> links[token]?.takeIf { it.kind == kind && canServe(it) } },
            isHeld = { isHeld },
            recordRefusedDownload = { refusedPaths += it.path },
            appFolders = AppFolders { pkg -> "/data/user/0/$pkg".takeIf { pkg == Wire.BROKER_PACKAGE } },
            listCurrentSandboxes = { emptyMap() },
            recordDownload = { link, path -> downloads += link.connectionId to path },
            findContentStamp = { path, _ -> contentStamps[path] },
        ),
        recordHeartbeatAndAnswer = { JsonObject(emptyMap()) },
    )

    private fun share(path: String, contentStamp: String? = null) =
        Links.Link(SHARE, LinkKind.Known.SHARE, path, null, Long.MAX_VALUE, false, false, 0L, "conn1", 1L, contentStamp)

    private suspend fun peekShare() = rpc.call(BrokerRequest.Share.buildPeek(SHARE))

    private suspend fun claimShare() = rpc.call(BrokerRequest.Share.buildClaim(SHARE))

    @Test fun aShareIsServedFromTheAgentsHome() = runBlocking {
        links[SHARE] = share(FRONT_NOTE)
        val reply = assertIs<FileReply.Available<FileReply.Share>>(FileReply.parseShare(claimShare()))
        assertEquals(FRONT_NOTE, reply.file.path)
        assertEquals(FrontHome.parse("conn1"), reply.file.frontHome)
        assertNull(reply.file.sandbox)
        assertEquals(listOf("conn1" to FRONT_NOTE), downloads)
    }

    @Test fun anUploadIsServedToTheAgentsHome() = runBlocking {
        links[UPLOAD] = Links.Link(UPLOAD, LinkKind.Known.UPLOAD, "$FRONT_AGENTS/conn2/home/inbox", null, Long.MAX_VALUE, true, false, 1024L, "conn2", 1L)
        val reply = assertIs<FileReply.Available<FileReply.Upload>>(FileReply.parseUpload(rpc.call(BrokerRequest.Upload.buildPeek(UPLOAD))) { error(it) })
        assertEquals("$FRONT_AGENTS/conn2/home/inbox", reply.file.dir)
        assertEquals(FrontHome.parse("conn2"), reply.file.frontHome)
    }

    @Test fun aShareOfAnotherAgentsHomeIsNotServed() = runBlocking {
        links[SHARE] = share("$FRONT_AGENTS/conn2/home/note.txt")
        assertEquals(JsonNull, claimShare())
        assertEquals(emptyList(), downloads)
    }

    @Test fun aHeldShareIsRefusedAndRecorded() = runBlocking {
        links[SHARE] = share(FRONT_NOTE)
        isHeld = true
        assertEquals(JsonNull, claimShare())
        assertEquals(listOf(FRONT_NOTE), refusedPaths)
        assertEquals(emptyList(), downloads)
    }

    @Test fun aShareWhoseContentChangedSinceItWasApprovedIsNotServed(): Unit = runBlocking {
        links[SHARE] = share(FRONT_NOTE, contentStamp = "approved")
        for (current in listOf(null, "edited")) {
            if (current != null) contentStamps[FRONT_NOTE] = current
            assertEquals(JsonNull, peekShare())
            assertEquals(JsonNull, claimShare())
        }
        assertEquals(emptyList(), downloads)
        contentStamps[FRONT_NOTE] = "approved"
        assertIs<FileReply.Available<FileReply.Share>>(FileReply.parseShare(peekShare()))
    }

    private companion object {
        const val SHARE = "shareTok"
        const val UPLOAD = "uploadTok"
        const val FRONT_AGENTS = "/data/user/0/app.receptor.broker/files/agents"
        const val FRONT_NOTE = "$FRONT_AGENTS/conn1/home/note.txt"
    }
}
