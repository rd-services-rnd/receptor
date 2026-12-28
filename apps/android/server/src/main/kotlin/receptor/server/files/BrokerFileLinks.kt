package receptor.server.files

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.FailureRecorder
import receptor.core.runOrLetRecorderHandleFailure
import receptor.core.wire.BrokerMethod
import receptor.core.wire.BrokerRequest
import receptor.core.wire.FileReply
import receptor.server.broker.BrokerTransport

class BrokerFileLinks(
    private val transport: BrokerTransport,
    override val sandboxFiles: SandboxLinkFiles? = null,
    private val recordFailure: FailureRecorder,
) : FileLinks {
    private suspend fun share(request: BrokerRequest.Share): SharedFile? {
        val reply = FileReply.parseShare(transport.rpc(BrokerMethod.FILES_SHARE, request.toWire()))
        return when (reply) {
            is FileReply.Available -> reply.file.let { SharedFile(it.path, it.sandbox, it.frontHome) }
            FileReply.Unavailable -> null
        }
    }

    override suspend fun peekShare(token: String) = share(BrokerRequest.Share.buildPeek(token))
    override suspend fun claimShare(token: String) = share(BrokerRequest.Share.buildClaim(token))

    private suspend fun upload(request: BrokerRequest.Upload): UploadTarget? {
        val reply = FileReply.parseUpload(transport.rpc(BrokerMethod.FILES_UPLOAD, request.toWire()), recordFailure)
        return when (reply) {
            is FileReply.Available -> reply.file.let { UploadTarget(it.dir, it.maxBytes.getOrThrow(), it.sandbox, it.frontHome) }
            FileReply.Unavailable -> null
        }
    }

    override suspend fun peekUpload(token: String) = upload(BrokerRequest.Upload.buildPeek(token))
    override suspend fun claimUpload(token: String) = upload(BrokerRequest.Upload.buildClaim(token))

    override suspend fun uploaded(token: String, path: String, bytes: Long) {
        recordFailure.runOrLetRecorderHandleFailure("Upload completion reporting failed") {
            transport.rpc(BrokerMethod.FILES_UPLOADED, buildJsonObject { put("token", token); put("path", path); put("bytes", bytes.toString()) })
        }
    }
}
