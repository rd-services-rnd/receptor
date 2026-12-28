package app.receptor.broker.modules

import android.os.Binder
import android.os.Parcel
import app.receptor.broker.BrokerLog
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import receptor.core.modules.ModuleProtocol
import receptor.core.wire.EgressHostCall
import receptor.server.egress.BrokerEgressClient

internal typealias EgressReceiver = suspend (EgressHostCall, String) -> String

internal class EgressHostCallback(
    private val isCallerAllowed: (Int) -> Boolean,
    private val receive: EgressReceiver,
) : Binder() {
    init {
        attachInterface(null, EgressHostCall.DESCRIPTOR)
    }

    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        val operation = EgressHostCall.find(code) ?: return super.onTransact(code, data, reply, flags)
        if (!ModuleProtocol.isSynchronous(flags) || reply == null) return false
        val result = BrokerLog.catchAndRecordFailure("Egress host callback refused") {
            check(isCallerAllowed(getCallingUid()))
            data.enforceInterface(EgressHostCall.DESCRIPTOR)
            val json = checkNotNull(data.readString())
            require(data.dataAvail() == 0)
            runBlocking {
                withTimeout(BrokerEgressClient.ASK_TIMEOUT_MS.toLong()) { receive(operation, json) }
            }
        }.getOrNull()
        reply.writeNoException()
        reply.writeInt(if (result == null) ModuleProtocol.REFUSED else ModuleProtocol.ACCEPTED)
        if (result != null) reply.writeString(result)
        return true
    }
}
