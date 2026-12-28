package app.receptor.runtime

import android.app.Service
import android.content.Intent
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import app.receptor.module.BrokerCaller
import receptor.core.modules.ModuleInterface.Standard
import receptor.core.modules.ModuleProtocol
import receptor.core.sandbox.SandboxBinder

class CodeModuleService : Service() {
    private lateinit var binder: CodeModuleBinder

    override fun onCreate() {
        super.onCreate()
        val caller = BrokerCaller(this, RuntimeLog::recordFailure)
        binder = CodeModuleBinder(
            CodeModuleDispatch(
                isCallerAllowed = caller::isAllowed,
                isBinderLive = IBinder::isBinderAlive,
                leases = RuntimeApp.of(this).egressLeases,
                recordFailure = RuntimeLog::recordFailure,
            ),
        )
    }

    override fun onUnbind(intent: Intent?): Boolean {
        RuntimeApp.of(this).egressLeases.closeAll()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        RuntimeApp.of(this).egressLeases.closeAll()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? =
        if (intent?.action == ModuleProtocol.DISCOVERY_ACTION) binder else null

    private class CodeModuleBinder(
        private val dispatch: CodeModuleDispatch<IBinder>,
    ) : Binder() {
        init {
            attachInterface(null, Standard.CODE.descriptor)
        }

        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            val answer = dispatch.dispatch(code, getCallingUid(), ParcelInbound(data))
                ?: return super.onTransact(code, data, reply, flags)
            writeReply(answer, reply)
            return true
        }
    }

    private class ParcelInbound(private val data: Parcel) : CodeModuleInbound<IBinder> {
        override fun enforceInterface() = data.enforceInterface(Standard.CODE.descriptor)

        override fun readJson(): String? = data.readString()

        override fun readBinder(): IBinder? = data.readStrongBinder()

        override fun hasTrailingData(): Boolean = data.dataAvail() != 0
    }

    private companion object {
        fun writeReply(answer: CodeModuleAnswer, reply: Parcel?) {
            if (reply == null) return
            reply.writeNoException()
            when (answer) {
                CodeModuleAnswer.Refused -> reply.writeInt(SandboxBinder.REFUSED)
                is CodeModuleAnswer.Opened<*> -> {
                    reply.writeInt(SandboxBinder.ACCEPTED)
                    reply.writeStrongBinder(answer.callback as IBinder)
                }
                is CodeModuleAnswer.Accepted -> {
                    reply.writeInt(SandboxBinder.ACCEPTED)
                    reply.writeString(answer.json)
                }
            }
        }
    }
}
