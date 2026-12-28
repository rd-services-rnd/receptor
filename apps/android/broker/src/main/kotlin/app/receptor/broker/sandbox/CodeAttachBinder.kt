package app.receptor.broker.sandbox

import app.receptor.broker.BrokerApp
import app.receptor.broker.connection.SocketCommandStream
import android.os.Binder
import android.os.Parcel
import android.os.ParcelFileDescriptor
import receptor.core.auth.Connection
import receptor.core.sandbox.SandboxAssignment
import receptor.core.wire.CodeAttach
import java.io.Closeable
import java.io.FileInputStream
import java.io.FileOutputStream

internal class CodeAttachBinder(private val attach: CodeRunAttach<ParcelFileDescriptor>) : Binder(), Closeable {
    val isActive: Boolean get() = attach.isActive

    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        val accepted = attach.openCommand(code, getCallingUid(), ParcelInbound(data))
            ?: return super.onTransact(code, data, reply, flags)
        reply?.writeNoException()
        reply?.writeInt(if (accepted) CodeAttach.ACCEPTED else CodeAttach.REFUSED)
        return true
    }

    override fun close() = attach.close()

    private class ParcelInbound(private val data: Parcel) : CodeAttachInbound<ParcelFileDescriptor> {
        override fun enforceInterface() = data.enforceInterface(CodeAttach.DESCRIPTOR)

        override fun readFileDescriptor(): ParcelFileDescriptor? = data.readFileDescriptor()
    }

    companion object {
        fun openParcelStream(pfd: ParcelFileDescriptor): AttachedCommandStream = AttachedCommandStream(
            input = FileInputStream(pfd.fileDescriptor),
            output = FileOutputStream(pfd.fileDescriptor),
            wakeAndClose = {
                SocketCommandStream.shutdownSoBlockedReaderWakes(pfd)
                SocketCommandStream.closeQuietly(pfd)
            },
        )

        fun forBroker(
            app: BrokerApp,
            connection: Connection,
            callId: String,
            assignment: SandboxAssignment,
            approvedSlotUid: Int,
            isEndpointCurrent: () -> Boolean,
            slotHome: String,
            timeoutMs: Long,
            onEnd: () -> Unit = {},
        ): CodeAttachBinder = CodeAttachBinder(
            CodeRunAttach(
                parentScope = app.scope,
                admission = app.commandAdmission,
                clock = app.clock,
                connectionId = connection.id,
                connectionGrant = connection.grant,
                callId = callId,
                assignment = assignment,
                approvedSlotUid = approvedSlotUid,
                isEndpointCurrent = isEndpointCurrent,
                isAssignmentCurrent = { app.sandboxStore.find(connection.id) == assignment },
                slotHome = slotHome,
                timeoutMs = timeoutMs,
                isHeld = { app.approvals.waitingFor(connection.id, callId) != null },
                openStream = ::openParcelStream,
                onEnd = onEnd,
            ),
        )
    }
}
