package app.receptor.module

import android.os.IBinder
import android.os.Parcel
import android.os.SystemClock
import receptor.core.catchAndRecordFailure
import receptor.core.modules.ModuleProtocol
import receptor.core.modules.ModuleEvent
import receptor.core.modules.ModuleEventRate

internal class RemoteModuleCallback<A>(
    private val binder: IBinder,
    private val event: ModuleEvent<A>,
    private val recordFailure: (String) -> Unit,
    private val disconnected: () -> Unit,
) : AutoCloseable {
    private val rate = ModuleEventRate()
    private val death = IBinder.DeathRecipient(disconnected)

    fun linkToDeath() { binder.linkToDeath(death, 0) }

    fun send(value: A): Boolean {
        val json = recordFailure.catchAndRecordFailure("Invalid module callback payload") {
            event.encode(value)
        }.getOrNull() ?: return true
        if (!rate.take(SystemClock.elapsedRealtime())) return true
        val parcel = Parcel.obtain()
        return try {
            recordFailure.catchAndRecordFailure("Module callback failed") {
                parcel.writeInterfaceToken(ModuleProtocol.CALLBACK_DESCRIPTOR)
                parcel.writeString(json)
                check(binder.transact(event.code, parcel, null, IBinder.FLAG_ONEWAY))
            }.isSuccess
        } finally {
            parcel.recycle()
        }
    }

    override fun close() {
        recordFailure.catchAndRecordFailure("Module callback removal failed") { binder.unlinkToDeath(death, 0) }
    }
}
