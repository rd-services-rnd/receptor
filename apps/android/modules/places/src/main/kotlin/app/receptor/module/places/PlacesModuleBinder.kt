package app.receptor.module.places

import android.content.Context
import android.os.Binder
import android.os.Parcel
import android.os.SystemClock
import app.receptor.module.BrokerCaller
import receptor.core.catchAndRecordFailure
import receptor.core.modules.ModuleProtocol
import receptor.core.modules.places.PlacesCall
import receptor.core.modules.places.PlacesRefusal
import java.util.concurrent.atomic.AtomicBoolean

internal class PlacesModuleBinder(private val context: Context) : Binder(), AutoCloseable {
    private val caller = BrokerCaller(context, PlacesLog::recordFailure)
    private val busy = AtomicBoolean()
    private var closed = false

    init { attachInterface(null, PlacesCall.targetInterface.descriptor) }

    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        val deadlineMs = SystemClock.elapsedRealtime() + ModuleProtocol.CALL_TIMEOUT_MS
        if (!caller.isAllowed(getCallingUid())) throw SecurityException("Caller is not the trusted Receptor app")
        if (code != PlacesCall.code) return super.onTransact(code, data, reply, flags)
        data.enforceInterface(PlacesCall.targetInterface.descriptor)
        if (reply == null || !ModuleProtocol.isSynchronous(flags)) return false
        if (!busy.compareAndSet(false, true)) return write(reply, PlacesRefusal.BUSY)
        try {
            val (args, callback) = PlacesLog::recordFailure.catchAndRecordFailure("Invalid Places module arguments") {
                val args = PlacesCall.parseRequest(checkNotNull(data.readString()))
                val callback = data.readStrongBinder()
                require(data.dataAvail() == 0 && args.isWatching == (callback != null))
                args to callback
            }.getOrNull() ?: return write(reply, PlacesRefusal.INVALID)

            val identity = clearCallingIdentity()
            try {
                val result = PlacesLog::recordFailure.catchAndRecordFailure("Places registration failed") {
                    synchronized(this) {
                        check(!closed)
                        PlacesWatch.replace(context, args, callback, deadlineMs)
                    }
                }
                return write(reply, when {
                    result.isSuccess -> null
                    SystemClock.elapsedRealtime() >= deadlineMs -> PlacesRefusal.TIMEOUT
                    result.exceptionOrNull() is SecurityException -> PlacesRefusal.UNAVAILABLE
                    else -> PlacesRefusal.FAILED
                })
            } finally {
                restoreCallingIdentity(identity)
            }
        } finally {
            busy.set(false)
        }
    }

    private fun write(reply: Parcel, refusal: PlacesRefusal?): Boolean {
        reply.writeNoException()
        reply.writeInt(if (refusal == null) ModuleProtocol.ACCEPTED else ModuleProtocol.REFUSED)
        reply.writeString(refusal?.encode() ?: PlacesCall.encodeReply())
        return true
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        PlacesWatch.stop()
    }
}
