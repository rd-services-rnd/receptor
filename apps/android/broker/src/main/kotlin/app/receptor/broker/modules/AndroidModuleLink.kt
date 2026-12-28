package app.receptor.broker.modules

import android.os.IBinder
import android.os.Parcel
import android.os.SystemClock
import app.receptor.broker.BrokerLog
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import receptor.core.modules.ModuleProtocol
import receptor.core.modules.ModuleInterface.Standard

internal class AndroidModuleLink(
    private val binder: IBinder,
    private val endpoint: ModuleEndpoint,
    override val ended: CompletableDeferred<Unit>,
    private val transactions: CoroutineDispatcher,
    private val isCallbackCaller: (Int, ModuleEndpoint) -> Boolean,
    private val unbind: () -> Unit,
) : ModuleLink {
    private val callbacks = mutableMapOf<Int, ModuleCallback>()
    private val death = IBinder.DeathRecipient { ended.complete(Unit) }

    fun linkToDeath(): Boolean = BrokerLog.catchAndRecordFailure("Module death registration failed") {
        binder.linkToDeath(death, 0)
        true
    }.getOrNull() == true

    override suspend fun transact(request: ModuleTransaction): ModulePacket = withContext(transactions) {
        check(!ended.isCompleted)
        val deadline = SystemClock.elapsedRealtime() + request.timeoutMs
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        val callback = buildCallback(request)
        var didRegister = false
        try {
            data.writeInterfaceToken(endpoint.standard.descriptor)
            data.writeString(request.json)
            request.pinSink?.let(data::writeStrongBinder)
            request.activity?.let { data.writeTypedObject(it, 0) }
            request.egress?.let { receive ->
                data.writeStrongBinder(EgressHostCallback({ uid -> !ended.isCompleted && isCallbackCaller(uid, endpoint) }, receive))
            }
            if (request.callbackEvent != null) data.writeStrongBinder(callback)
            if (!binder.transact(request.code, data, reply, 0)) throw UnsupportedModuleCall()
            reply.readException()
            val status = reply.readInt()
            check(status == ModuleProtocol.ACCEPTED || status == ModuleProtocol.REFUSED)
            if (endpoint.standard == Standard.CODE && status == ModuleProtocol.REFUSED) {
                check(reply.dataAvail() == 0)
                return@withContext ModulePacket(status, "")
            }
            if (request.egress != null) {
                val proxy = checkNotNull(reply.readStrongBinder())
                check(reply.dataAvail() == 0 && proxy.isBinderAlive && !ended.isCompleted)
                return@withContext ModulePacket(status, "", proxy = proxy)
            }
            val json = checkNotNull(reply.readString())
            check(json.length <= ModuleProtocol.REPLY_MAX_BYTES && json.toByteArray().size <= ModuleProtocol.REPLY_MAX_BYTES)
            val accepted = status == ModuleProtocol.ACCEPTED
            if (accepted && endpoint.standard == Standard.SCREEN && request.code == receptor.core.modules.screen.ScreenCall.PREPARE_PIN.code) {
                val sink = checkNotNull(reply.readStrongBinder())
                check(reply.dataAvail() == 0 && sink.isBinderAlive && !ended.isCompleted)
                return@withContext ModulePacket(status, json, proxy = sink)
            }
            val png = if (accepted && request.repliesFd) {
                checkNotNull(reply.readFileDescriptor()).use { descriptor ->
                    check(reply.dataAvail() == 0)
                    ModulePngStream.read(descriptor.fileDescriptor, deadline)
                }
            } else {
                check(reply.dataAvail() == 0)
                null
            }
            currentCoroutineContext().ensureActive()
            check(!ended.isCompleted)
            if (accepted) {
                request.validateRegistration?.invoke(json)
                request.callbackEvent?.let { event -> commitRegistration(event.code, callback) }
                didRegister = true
            }
            ModulePacket(status, json, png)
        } finally {
            if (!didRegister) callback?.close()
            reply.recycle()
            data.recycle()
        }
    }

    private fun buildCallback(request: ModuleTransaction): ModuleCallback? {
        val event = request.callbackEvent ?: return null
        val receive = request.onEvent ?: return null
        return ModuleCallback(event.code, { uid -> !ended.isCompleted && isCallbackCaller(uid, endpoint) }, receive)
    }

    private fun commitRegistration(code: Int, callback: ModuleCallback?) = synchronized(callbacks) {
        check(!ended.isCompleted)
        callbacks.remove(code)?.close()
        if (callback != null) {
            callbacks[code] = callback
            callback.activate()
        }
    }

    override fun close() {
        ended.complete(Unit)
        synchronized(callbacks) {
            callbacks.values.forEach(ModuleCallback::close)
            callbacks.clear()
        }
        BrokerLog.runOrLetRecorderHandleFailure("Module death registration removal failed") { binder.unlinkToDeath(death, 0) }
        unbind()
    }
}
