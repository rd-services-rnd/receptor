package app.receptor.module.screen

import android.os.Binder
import android.os.Parcel
import android.os.SystemClock
import app.receptor.module.BrokerCaller
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import receptor.core.catchAndRecordFailure
import receptor.core.modules.ModuleProtocol
import receptor.core.modules.pin.PinSink
import java.util.concurrent.atomic.AtomicBoolean

internal class PinCapability(
    private val caller: BrokerCaller,
    private val scope: CoroutineScope,
    private val busy: AtomicBoolean,
    private val deadlineMs: Long,
    private val target: PinTarget,
) : Binder() {
    private val use = PinUse(deadlineMs)

    init {
        attachInterface(null, PinSink.DESCRIPTOR)
    }

    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        if (code != PinSink.TYPE) return super.onTransact(code, data, reply, flags)
        if (reply == null || !ModuleProtocol.isSynchronous(flags)) return false
        data.enforceInterface(PinSink.DESCRIPTOR)
        val result = ScreenLog::recordFailure.catchAndRecordFailure("PIN hand-off failed") {
            check(use.claim(caller.isPinUnlock(getCallingUid()), SystemClock.elapsedRealtime()))
            val pin = PinSink.parse(checkNotNull(data.readString()))
            require(data.dataAvail() == 0)
            check(busy.compareAndSet(false, true))
            try {
                runBlocking(scope.coroutineContext) {
                    withTimeout(deadlineMs - SystemClock.elapsedRealtime()) { target.type(pin) }
                }
            } finally {
                busy.set(false)
            }
        }
        reply.writeNoException()
        reply.writeInt(if (result.isSuccess) ModuleProtocol.ACCEPTED else ModuleProtocol.REFUSED)
        reply.writeString("{}")
        return true
    }
}

internal class PinUse(private val deadlineMs: Long) {
    private val claimed = AtomicBoolean()

    fun claim(trusted: Boolean, nowMs: Long): Boolean =
        trusted && nowMs < deadlineMs && claimed.compareAndSet(false, true)
}
