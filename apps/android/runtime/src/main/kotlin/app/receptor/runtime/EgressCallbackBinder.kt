package app.receptor.runtime

import android.content.Context
import android.content.pm.PackageManager
import android.os.Binder
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructTimeval
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import receptor.core.sandbox.SandboxEgress
import receptor.core.sandbox.SandboxSlot
import receptor.server.egress.EgressClientConnection
import receptor.server.egress.EgressProxyHandler
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.Semaphore

class EgressCallbackBinder(
    private val context: Context,
    private val slot: SandboxSlot,
    private val scope: CoroutineScope,
    private val handler: EgressProxyHandler,
    private val admits: (Int) -> Boolean = { true },
) : Binder() {
    private val permits = Semaphore(SandboxEgress.MAX_CONNECTIONS_PER_SLOT)

    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        if (code != SandboxEgress.PASS_SOCKET_CODE) return super.onTransact(code, data, reply, flags)
        data.enforceInterface(SandboxEgress.CALLBACK_DESCRIPTOR)
        val callingUid = getCallingUid()
        val pfd = data.readFileDescriptor()
        if (!admits(callingUid) || !isTrustedSlotCaller(callingUid)) {
            RuntimeLog.recordFailure("Egress callback caller rejected")
            RuntimeLog.runOrLetRecorderHandleFailure("Rejected egress socket close failed") { pfd?.close() }
            return false
        }
        if (pfd == null) {
            RuntimeLog.recordFailure("Egress callback missing socket")
            return false
        }
        if (!permits.tryAcquire()) {
            RuntimeLog.recordEvent("Egress connection limit reached")
            RuntimeLog.runOrLetRecorderHandleFailure("Over-limit egress socket close failed") { pfd.close() }
            reply?.writeNoException()
            reply?.writeInt(0)
            return true
        }
        scope.launch(Dispatchers.IO) {
            try {
                handler.handle(slot, callingUid, PfdEgressClientConnection(pfd))
            } finally {
                permits.release()
            }
        }
        reply?.writeNoException()
        reply?.writeInt(1)
        return true
    }

    private fun isTrustedSlotCaller(callingUid: Int): Boolean {
        val pm = context.packageManager
        if (pm.checkSignatures(context.packageName, slot.packageName) != PackageManager.SIGNATURE_MATCH) return false
        val expectedUid = try {
            pm.getPackageUid(slot.packageName, 0)
        } catch (e: PackageManager.NameNotFoundException) {
            RuntimeLog.recordFailure("Egress slot package lookup failed")
            return false
        }
        return callingUid == expectedUid
    }

    private class PfdEgressClientConnection(private val pfd: ParcelFileDescriptor) : EgressClientConnection {
        private val shutdownLock = Any()
        private var isShutDown = false
        private var isClosed = false
        override val input: InputStream = FileInputStream(pfd.fileDescriptor)
        override val output: OutputStream = FileOutputStream(pfd.fileDescriptor)

        override fun shutdownOutput() {
            synchronized(shutdownLock) {
                if (isClosed || isShutDown) return
                try {
                    Os.shutdown(pfd.fileDescriptor, OsConstants.SHUT_WR)
                } catch (e: ErrnoException) {
                    RuntimeLog.recordFailure("Egress socket output shutdown failed")
                }
            }
        }

        override fun setSoTimeout(timeoutMs: Int) {
            synchronized(shutdownLock) {
                if (isClosed) return
                try {
                    val tv = StructTimeval.fromMillis(timeoutMs.toLong())
                    Os.setsockoptTimeval(pfd.fileDescriptor, OsConstants.SOL_SOCKET, OsConstants.SO_RCVTIMEO, tv)
                    Os.setsockoptTimeval(pfd.fileDescriptor, OsConstants.SOL_SOCKET, OsConstants.SO_SNDTIMEO, tv)
                } catch (e: ErrnoException) {
                    RuntimeLog.recordFailure("Egress socket timeout update failed")
                }
            }
        }

        override fun abort() {
            synchronized(shutdownLock) {
                if (isClosed || isShutDown) return
                isShutDown = true
                try {
                    Os.shutdown(pfd.fileDescriptor, OsConstants.SHUT_RDWR)
                } catch (e: ErrnoException) {
                    RuntimeLog.recordFailure("Egress socket shutdown failed")
                }
            }
        }

        override fun close() {
            synchronized(shutdownLock) {
                if (isClosed) return
                if (!isShutDown) {
                    isShutDown = true
                    try {
                        Os.shutdown(pfd.fileDescriptor, OsConstants.SHUT_RDWR)
                    } catch (e: ErrnoException) {
                        RuntimeLog.recordFailure("Egress socket shutdown failed")
                    }
                }
                isClosed = true
                RuntimeLog.runOrLetRecorderHandleFailure("Egress socket close failed") { pfd.close() }
            }
        }
    }
}
