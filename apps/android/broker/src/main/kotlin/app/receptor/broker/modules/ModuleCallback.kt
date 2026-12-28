package app.receptor.broker.modules

import android.os.Binder
import android.os.Parcel
import android.os.SystemClock
import app.receptor.broker.BrokerLog
import receptor.core.modules.ModuleEventRate
import receptor.core.modules.ModuleProtocol

internal class ModuleCallback(
    private val expectedCode: Int,
    private val isCallerAllowed: (Int) -> Boolean,
    private val receive: (String) -> Unit,
) : Binder(), AutoCloseable {
    @Volatile
    private var isRegistered = false
    private val rate = ModuleEventRate()

    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        if (code != expectedCode || !ModuleProtocol.isOneWay(flags) || !isRegistered) return false
        val uid = getCallingUid()
        BrokerLog.runOrLetRecorderHandleFailure("Invalid module callback") {
            check(isCallerAllowed(uid))
            if (!rate.take(SystemClock.elapsedRealtime())) return true
            data.enforceInterface(ModuleProtocol.CALLBACK_DESCRIPTOR)
            val json = checkNotNull(data.readString())
            check(data.dataAvail() == 0)
            if (isRegistered) receive(json)
        }
        return true
    }

    fun activate() { isRegistered = true }

    override fun close() { isRegistered = false }
}
