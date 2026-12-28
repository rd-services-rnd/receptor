package app.receptor.sandbox

import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.os.ParcelFileDescriptor
import receptor.core.sandbox.SandboxBinder

internal class SandboxStub(private val dispatch: SandboxDispatch<ParcelFileDescriptor, IBinder>) : Binder() {
    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        val answer = dispatch.dispatch(code, getCallingUid(), ParcelInbound(data)) ?: return super.onTransact(code, data, reply, flags)
        write(answer, reply)
        return true
    }

    private class ParcelInbound(private val data: Parcel) : SandboxInbound<ParcelFileDescriptor, IBinder> {
        override fun enforceInterface() = data.enforceInterface(SandboxBinder.DESCRIPTOR)

        override fun readJson(): String? = data.readString()

        override fun readFileDescriptor(): ParcelFileDescriptor? = data.readFileDescriptor()

        override fun readBinder(): IBinder? = data.readStrongBinder()
    }

    private fun write(answer: SandboxAnswer, reply: Parcel?) {
        if (reply == null) {
            if (answer is SandboxAnswer.AcceptedWithFd) answer.fd.close()
            return
        }
        reply.writeNoException()
        when (answer) {
            SandboxAnswer.Refused -> reply.writeInt(SandboxBinder.REFUSED)
            SandboxAnswer.FileAlreadyExists -> reply.writeInt(SandboxBinder.FILE_ALREADY_EXISTS)
            SandboxAnswer.Accepted -> reply.writeInt(SandboxBinder.ACCEPTED)
            is SandboxAnswer.AcceptedWithJson -> {
                reply.writeInt(SandboxBinder.ACCEPTED)
                reply.writeString(answer.json)
            }
            is SandboxAnswer.AcceptedWithFd -> {
                reply.writeInt(SandboxBinder.ACCEPTED)
                answer.fd.use { reply.writeFileDescriptor(it.fileDescriptor) }
            }
        }
    }
}
