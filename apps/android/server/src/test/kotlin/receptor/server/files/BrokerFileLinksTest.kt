package receptor.server.files

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.files.FrontHome
import receptor.core.sandbox.SandboxSlot
import receptor.core.wire.BrokerMethod
import receptor.core.wire.BrokerRequest
import receptor.core.wire.FileReply
import receptor.server.broker.BrokerTransport
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BrokerFileLinksTest {
    private data class SentRpc(val method: BrokerMethod, val params: JsonObject, val timeoutMs: Int)

    private val sent = mutableListOf<SentRpc>()
    private val failures = mutableListOf<String>()
    private var handler: (BrokerMethod, JsonObject, Int) -> JsonElement = { _, _, _ -> JsonNull }
    private val links = BrokerFileLinks(
        transport = BrokerTransport { method, params, timeoutMs ->
            sent += SentRpc(method, params, timeoutMs)
            handler(method, params, timeoutMs)
        },
        recordFailure = failures::add,
    )

    @Test fun peekAndClaimShareMapWireRequestsAndReplies() = runTest {
        val sandbox = FileReply.Sandbox(SandboxSlot.OFFLINE1, "assign-1")
        handler = { _, _, _ -> FileReply.buildShare("/home/photo.jpg", sandbox) }

        assertEquals(SharedFile("/home/photo.jpg", sandbox, null), links.peekShare("tok-1"))
        handler = { _, _, _ -> JsonNull }
        assertNull(links.claimShare("tok-2"))

        assertEquals(
            listOf(
                SentRpc(BrokerMethod.FILES_SHARE, BrokerRequest.Share.buildPeek("tok-1").toWire(), BrokerTransport.DEFAULT_TIMEOUT_MS),
                SentRpc(BrokerMethod.FILES_SHARE, BrokerRequest.Share.buildClaim("tok-2").toWire(), BrokerTransport.DEFAULT_TIMEOUT_MS),
            ),
            sent,
        )
    }

    @Test fun peekAndClaimUploadMapWireRequestsAndReplies() = runTest {
        val frontHome = FrontHome.parse("conn-1")
        handler = { _, _, _ -> FileReply.buildUpload("/uploads", 4096L, sandbox = null, frontHome = frontHome) }

        assertEquals(UploadTarget("/uploads", 4096L, null, frontHome), links.peekUpload("up-1"))
        handler = { _, _, _ -> JsonNull }
        assertNull(links.claimUpload("up-2"))

        assertEquals(
            listOf(
                SentRpc(BrokerMethod.FILES_UPLOAD, BrokerRequest.Upload.buildPeek("up-1").toWire(), BrokerTransport.DEFAULT_TIMEOUT_MS),
                SentRpc(BrokerMethod.FILES_UPLOAD, BrokerRequest.Upload.buildClaim("up-2").toWire(), BrokerTransport.DEFAULT_TIMEOUT_MS),
            ),
            sent,
        )
    }

    @Test fun uploadedReportsCompletionAndRecordsFailureWhenTransportThrows() = runTest {
        handler = { _, _, _ -> JsonPrimitive(true) }
        links.uploaded("up-1", "/uploads/note.txt", 128L)
        assertEquals(
            SentRpc(
                BrokerMethod.FILES_UPLOADED,
                buildJsonObject { put("token", "up-1"); put("path", "/uploads/note.txt"); put("bytes", "128") },
                BrokerTransport.DEFAULT_TIMEOUT_MS,
            ),
            sent.single(),
        )

        handler = { _, _, _ -> throw IOException("gone") }
        links.uploaded("up-2", "/uploads/fail.txt", 64L)
        assertEquals(listOf("Upload completion reporting failed"), failures)
    }
}
