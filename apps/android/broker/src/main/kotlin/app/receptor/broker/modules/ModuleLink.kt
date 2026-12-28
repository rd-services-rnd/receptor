package app.receptor.broker.modules

import kotlinx.coroutines.Deferred
import receptor.core.modules.ModuleEvent

internal class UnsupportedModuleCall : Exception()

internal interface ModuleLink : AutoCloseable {
    val ended: Deferred<Unit>

    suspend fun transact(request: ModuleTransaction): ModulePacket
}

internal fun interface ModuleConnector {
    suspend fun bind(endpoint: ModuleEndpoint): ModuleLink?
}

internal class ModuleTransaction(
    val code: Int,
    val json: String,
    val timeoutMs: Long,
    val repliesFd: Boolean,
    val callbackEvent: ModuleEvent<*>?,
    val onEvent: ((String) -> Unit)?,
    val validateRegistration: ((String) -> Unit)?,
    val egress: EgressReceiver? = null,
    val pinSink: android.os.IBinder? = null,
    val activity: android.app.PendingIntent? = null,
)

internal class ModulePacket(val status: Int, val json: String, val png: ByteArray? = null, val proxy: android.os.IBinder? = null)
