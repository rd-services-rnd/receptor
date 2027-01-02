package app.receptor.broker.connection

import app.receptor.androidkit.AndroidImageCodec
import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import receptor.core.cli.CommandFailure
import receptor.core.files.ViewOutcome
import receptor.core.mcp.Principal
import receptor.core.mcp.ToolName
import receptor.core.mcp.ViewInput
import receptor.core.policy.CameraAccess
import receptor.core.wire.BrokerRequest
import receptor.server.mcp.SessionPhotoViewer
import receptor.shell.ShownFile
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer

internal class SessionPhotos(private val app: BrokerApp) : SessionPhotoViewer {
    private val codec = AndroidImageCodec(BrokerLog::recordFailure)
    private val rpc by lazy { BrokerRpc(app, app.localFront) }

    override fun view(principal: Principal, file: File, input: ViewInput): ShownFile? {
        val sessions = app.camera.sessions
        val session = sessions.active() ?: return null
        if (session.access != CameraAccess.ASK_SESSION || !session.belongsTo(principal.connectionId, principal.grant)) return null
        val size = sessions.findSize(session, file.path) ?: return null
        if (!file.isFile || file.length() != size.toLong()) return null
        val bytes = ByteArray(size)
        try {
            file.inputStream().use { stream ->
                java.io.DataInputStream(stream).readFully(bytes)
                if (stream.read() != -1) return null
            }
        } catch (failure: IOException) {
            BrokerLog.recordFailure("Session photo unreadable")
            return null
        }
        if (!sessions.matches(session, file.path, bytes)) return null
        val crop = input.crop.getOrThrow()
        val image = codec.render(ByteBuffer.wrap(bytes), input.maxPx, crop?.toIntArray()) ?: return null
        try {
            app.camera.checkAccess(session)
        } catch (failure: CommandFailure) {
            BrokerLog.recordFailure("Session photo access ended")
            sessions.end(session, failure)
            return null
        }
        rpc.recordTool(session.actor, BrokerRequest.Audit(principal.grant, ToolName.VIEW.key, file.path, "ok"))
        val outcome = ViewOutcome.Image(file.path, image.mimeType, image.width, image.height, image.sourceWidth, image.sourceHeight, crop?.toIntArray()?.toList())
        return ShownFile(outcome, image.bytes)
    }
}
