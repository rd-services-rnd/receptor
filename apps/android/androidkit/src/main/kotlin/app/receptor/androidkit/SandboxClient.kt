package app.receptor.androidkit

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.os.RemoteException
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonObject
import receptor.core.FailureRecorder
import receptor.core.files.ViewOutcome
import receptor.core.modules.ModuleProtocol
import receptor.core.runOrLetRecorderHandleFailure
import receptor.core.sandbox.CodeSandboxLimits
import receptor.core.sandbox.SandboxBinder
import receptor.core.sandbox.SandboxCall
import receptor.core.sandbox.SandboxCallRules
import receptor.core.sandbox.SandboxReply
import receptor.core.sandbox.SandboxSlot
import receptor.shell.ShownFile

class SandboxClient(
    private val context: Context,
    private val slot: SandboxSlot,
    private val recordFailure: FailureRecorder,
    private val recordEvent: FailureRecorder,
    private val isApproved: () -> Boolean,
) {
    class Answer(val json: String?, val fd: ParcelFileDescriptor?, val isFileCollision: Boolean = false)

    inner class Held(private val stream: ParcelFileDescriptor, private val release: () -> Unit) {
        private val isClosed = AtomicBoolean(false)

        val input = FileInputStream(stream.fileDescriptor)
        val output = FileOutputStream(stream.fileDescriptor)

        fun close() {
            if (!isClosed.compareAndSet(false, true)) return
            try {
                Os.shutdown(stream.fileDescriptor, OsConstants.SHUT_RDWR)
            } catch (e: ErrnoException) {
                recordFailure("Sandbox stream shutdown failed")
            }
            recordFailure.runOrLetRecorderHandleFailure("Sandbox stream close failed") { stream.close() }
            release()
        }
    }

    private val bindLock = Mutex()
    private var users = 0
    @Volatile private var binder: IBinder? = null
    private var connection: ServiceConnection? = null

    suspend fun call(call: SandboxCall, json: String = SandboxBinder.NO_ARGUMENTS): Answer? =
        withAnswer(call, json, null) { it }

    suspend fun <T> withAnswer(
        call: SandboxCall,
        json: String,
        fd: ParcelFileDescriptor?,
        read: suspend (Answer?) -> T?,
    ): T? {
        val bound = acquire() ?: return null
        try {
            val answer = withContext(NonCancellable) { transact(bound, call, json, fd) }
            return read(answer)
        } finally {
            release()
        }
    }

    suspend fun startHeld(
        call: SandboxCall,
        json: String,
        attachEgress: Boolean = false,
        egressCallback: IBinder? = null,
        attach: IBinder? = null,
        canStart: () -> Boolean = { true },
    ): Held? {
        val bound = acquire() ?: return null
        if (attachEgress) {
            val attached = try {
                transact(bound, SandboxCall.EGRESS_ATTACH, SandboxBinder.NO_ARGUMENTS, fd = null, binderArg = egressCallback)
            } catch (e: Exception) {
                release()
                throw e
            }
            if (attached == null && egressCallback != null) {
                release()
                return null
            }
        }
        val (mine, theirs) = try {
            ParcelFileDescriptor.createSocketPair()
        } catch (e: IOException) {
            recordFailure("Sandbox stream could not be made")
            release()
            return null
        }
        val answer = try {
            transact(bound, call, json, theirs, attach, canStart)
        } catch (e: Exception) {
            recordFailure.runOrLetRecorderHandleFailure("Interrupted sandbox stream close failed") { mine.close() }
            release()
            throw e
        } finally {
            recordFailure.runOrLetRecorderHandleFailure("Sandbox stream end close failed") { theirs.close() }
        }
        if (answer == null) {
            recordFailure.runOrLetRecorderHandleFailure("Refused sandbox stream close failed") { mine.close() }
            release()
            return null
        }
        return Held(mine, ::release)
    }

    suspend fun copyHomeTo(target: SandboxClient): Boolean {
        if (call(SandboxCall.STOP_ALL) == null) return false
        return withAnswer(SandboxCall.EXPORT_HOME, SandboxBinder.NO_ARGUMENTS, null) { answer ->
            answer?.fd?.use { fd ->
                target.withAnswer(SandboxCall.IMPORT_HOME, SandboxBinder.NO_ARGUMENTS, fd) { it != null }
            }
        } == true
    }

    suspend fun view(arguments: JsonObject): ShownFile? {
        val (bytesIn, bytesOut) = try {
            ParcelFileDescriptor.createPipe().let { it[0] to it[1] }
        } catch (e: IOException) {
            recordFailure("Sandbox view pipe could not be made")
            return null
        }
        try {
            return ParcelFileDescriptor.AutoCloseInputStream(bytesIn).use { input ->
                withAnswer(SandboxCall.VIEW, arguments.toString(), bytesOut) { answer ->
                    bytesOut.close()
                    val json = answer?.json ?: return@withAnswer null
                    val outcome = try {
                        SandboxBinder.parse(ViewOutcome.serializer(), json)
                    } catch (e: SerializationException) {
                        recordFailure("Sandbox view answer unreadable")
                        return@withAnswer null
                    }
                    val bytes = withContext(Dispatchers.IO) {
                        input.readNBytes(CodeSandboxLimits.VIEW_MAX_BYTES + 1)
                    }
                    if (SandboxCallRules.admitsView(outcome, bytes.size)) ShownFile(outcome, bytes) else null
                }
            }
        } finally {
            recordFailure.runOrLetRecorderHandleFailure("Sandbox view pipe end close failed") { bytesOut.close() }
        }
    }

    private suspend fun transact(
        bound: IBinder,
        call: SandboxCall,
        json: String,
        fd: ParcelFileDescriptor?,
        binderArg: IBinder? = null,
        canStart: () -> Boolean = { true },
    ): Answer? = withContext(Dispatchers.IO) {
        if (!isApproved() || !canStart()) return@withContext null
        SandboxCallRules.requireRequestFits(json)
        if (SandboxCallRules.takesAttach(call)) requireNotNull(binderArg)
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(SandboxBinder.DESCRIPTOR)
            data.writeString(json)
            if (call.takesFd) data.writeFileDescriptor(requireNotNull(fd) { "a ${call.key} call needs its descriptor" }.fileDescriptor)
            if (SandboxCallRules.takesBinder(call)) data.writeStrongBinder(binderArg)
            if (!bound.transact(call.code, data, reply, 0)) {
                recordFailure("Sandbox does not know the call")
                return@withContext null
            }
            reply.readException()
            when (SandboxReply.read(call, reply.readInt())) {
                SandboxReply.FileCollision -> return@withContext Answer(null, null, isFileCollision = true)
                is SandboxReply.Refusal -> {
                    recordEvent("Sandbox refused a call")
                    return@withContext null
                }
                SandboxReply.Accepted -> Unit
            }
            Answer(if (call.repliesJson) reply.readString() else null, if (call.repliesFd) reply.readFileDescriptor() else null)
        } catch (e: RemoteException) {
            synchronized(this@SandboxClient) { if (binder === bound) binder = null }
            recordFailure("Sandbox call failed")
            null
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    private suspend fun acquire(): IBinder? = bindLock.withLock {
        synchronized(this) { users++ }
        binder?.takeIf { it.isBinderAlive }?.let { return@withLock it }
        var bound: IBinder? = null
        try {
            bound = bind()
            bound
        } finally {
            if (bound == null) release()
        }
    }

    private fun release() {
        synchronized(this) {
            users--
            unbindWhenIdle()
        }
    }

    private fun unbindWhenIdle() {
        if (users > 0) return
        val old = connection ?: return
        connection = null
        binder = null
        recordFailure.runOrLetRecorderHandleFailure("Sandbox unbind failed") { context.unbindService(old) }
    }

    private suspend fun bind(): IBinder? {
        if (!isApproved() || !isTrustedPackage()) {
            recordFailure("Sandbox service package could not be verified")
            return null
        }
        val ready = CompletableDeferred<IBinder?>()
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, service: IBinder) {
                synchronized(this@SandboxClient) {
                    if (connection !== this) return
                    binder = service.takeIf { isTrustedPackage() }
                    ready.complete(binder)
                }
            }

            override fun onServiceDisconnected(name: ComponentName) = clearBinding()
            override fun onBindingDied(name: ComponentName) = clearBinding()
            override fun onNullBinding(name: ComponentName) = clearBinding()

            private fun clearBinding() {
                synchronized(this@SandboxClient) {
                    if (connection !== this) return
                    binder = null
                    ready.complete(null)
                }
            }
        }
        synchronized(this) {
            connection?.let { old -> recordFailure.runOrLetRecorderHandleFailure("Old sandbox binding cleanup failed") { context.unbindService(old) } }
            binder = null
            connection = conn
        }
        val intent = Intent().setClassName(slot.packageName, SandboxBinder.MODULE_SERVICE)
        intent.action = ModuleProtocol.DISCOVERY_ACTION
        val isBinding = try {
            context.bindService(intent, conn, Context.BIND_AUTO_CREATE)
        } catch (e: SecurityException) {
            recordFailure("Sandbox binding refused")
            false
        }
        if (!isBinding) {
            synchronized(this) {
                connection = null
                recordFailure.runOrLetRecorderHandleFailure("Refused sandbox binding cleanup failed") { context.unbindService(conn) }
            }
            return null
        }
        val bound = withTimeoutOrNull(BIND_TIMEOUT_MS) { ready.await() }
        if (bound == null) recordFailure("Sandbox did not answer the binding")
        return bound
    }

    private fun isTrustedPackage(): Boolean =
        context.packageManager.checkSignatures(context.packageName, slot.packageName) == PackageManager.SIGNATURE_MATCH

    private companion object {
        const val BIND_TIMEOUT_MS = 10_000L
    }
}
