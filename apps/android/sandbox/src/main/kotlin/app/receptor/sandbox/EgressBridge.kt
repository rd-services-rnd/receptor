package app.receptor.sandbox

import android.net.LocalServerSocket
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.os.IBinder
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.RemoteException
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import app.receptor.shellkit.runOrLetRecorderHandleFailure
import receptor.core.sandbox.SandboxEgress
import java.io.File
import java.io.IOException

class EgressBridge(private val tmpDir: File) {
    private val socketDir = File(tmpDir, SandboxEgress.SOCKET_DIR_NAME)
    private val socketFile = File(socketDir, SandboxEgress.SOCKET_FILE_NAME)

    val socketPath: String get() = socketFile.absolutePath

    @Volatile private var activeServer: EgressListener<LocalServerSocket>? = null
    private var activeCallback: IBinder? = null
    private var deathRecipient: IBinder.DeathRecipient? = null

    @Synchronized
    fun attach(callback: IBinder?): Boolean {
        if (callback == null) {
            stop()
            return true
        }
        if (callback === activeCallback && activeServer != null && callback.isBinderAlive) return true
        stop()
        if (!prepareSocketDirectory()) return false
        val server = bindListener() ?: return false
        val recipient = IBinder.DeathRecipient { stopIfCurrent(callback) }
        try {
            callback.linkToDeath(recipient, 0)
        } catch (e: RemoteException) {
            SandboxLog.recordFailure("Egress callback link failed")
            closeServer(server)
            socketFile.delete()
            return false
        }
        activeServer = server
        activeCallback = callback
        deathRecipient = recipient
        startAcceptLoop(server, callback)
        return true
    }

    @Synchronized
    fun stop() {
        val callback = activeCallback
        val recipient = deathRecipient
        val server = activeServer
        activeCallback = null
        deathRecipient = null
        activeServer = null
        if (callback != null && recipient != null) {
            SandboxLog.runOrLetRecorderHandleFailure("Egress callback unlink failed") { callback.unlinkToDeath(recipient, 0) }
        }
        if (server != null) closeServer(server)
        socketFile.delete()
    }

    @Synchronized
    private fun stopIfCurrent(callback: IBinder) {
        if (activeCallback === callback) stop()
    }

    private fun prepareSocketDirectory(): Boolean {
        if (!socketDir.exists() && !socketDir.mkdirs()) {
            SandboxLog.recordFailure("Egress socket directory creation failed")
            return false
        }
        try {
            Os.chmod(socketDir.absolutePath, DIR_MODE)
        } catch (e: ErrnoException) {
            SandboxLog.recordFailure("Egress socket directory permissions failed")
            return false
        }
        if (socketFile.exists() && !socketFile.delete()) {
            SandboxLog.recordFailure("Stale egress socket removal failed")
            return false
        }
        return true
    }

    private fun bindListener(): EgressListener<LocalServerSocket>? {
        val bound = LocalSocket(LocalSocket.SOCKET_STREAM)
        try {
            bound.bind(LocalSocketAddress(socketFile.absolutePath, LocalSocketAddress.Namespace.FILESYSTEM))
            val server = LocalServerSocket(bound.fileDescriptor)
            Os.chmod(socketFile.absolutePath, SOCKET_MODE)
            return EgressListener(server, bound)
        } catch (e: IOException) {
            SandboxLog.recordFailure("Egress socket bind failed")
            SandboxLog.runOrLetRecorderHandleFailure("Failed egress bind socket close failed") { bound.close() }
            socketFile.delete()
            return null
        } catch (e: ErrnoException) {
            SandboxLog.recordFailure("Egress socket permissions failed")
            SandboxLog.runOrLetRecorderHandleFailure("Failed egress chmod socket close failed") { bound.close() }
            socketFile.delete()
            return null
        }
    }

    private fun startAcceptLoop(server: EgressListener<LocalServerSocket>, callback: IBinder) {
        val thread = Thread({
            while (activeServer === server) {
                val accepted = try {
                    server.server.accept()
                } catch (e: IOException) {
                    if (activeServer === server) SandboxLog.recordFailure("Egress socket accept failed")
                    break
                }
                forwardAccepted(accepted, callback)
            }
        }, THREAD_NAME)
        thread.isDaemon = true
        thread.start()
    }

    private fun forwardAccepted(accepted: LocalSocket, callback: IBinder) {
        try {
            if (accepted.peerCredentials.uid != Process.myUid()) {
                SandboxLog.recordFailure("Egress socket peer uid rejected")
                return
            }
            val pfd = ParcelFileDescriptor.dup(accepted.fileDescriptor)
            try {
                passDescriptor(callback, pfd)
            } finally {
                SandboxLog.runOrLetRecorderHandleFailure("Forwarded egress descriptor close failed") { pfd.close() }
            }
        } catch (e: RemoteException) {
            SandboxLog.recordFailure("Egress callback handoff failed")
            stopIfCurrent(callback)
        } catch (e: IOException) {
            SandboxLog.recordFailure("Egress socket handoff failed")
        } finally {
            SandboxLog.runOrLetRecorderHandleFailure("Accepted egress socket close failed") { accepted.close() }
        }
    }

    private fun passDescriptor(callback: IBinder, pfd: ParcelFileDescriptor) {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(SandboxEgress.CALLBACK_DESCRIPTOR)
            data.writeFileDescriptor(pfd.fileDescriptor)
            if (!callback.transact(SandboxEgress.PASS_SOCKET_CODE, data, reply, 0)) {
                SandboxLog.recordFailure("Egress callback refused socket")
                return
            }
            reply.readException()
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    private fun closeServer(server: EgressListener<LocalServerSocket>) {
        try {
            Os.shutdown(server.server.fileDescriptor, OsConstants.SHUT_RDWR)
        } catch (e: ErrnoException) {
            SandboxLog.recordFailure("Egress listener shutdown failed")
        }
        SandboxLog.runOrLetRecorderHandleFailure("Egress listener close failed") { server.close() }
    }

    private companion object {
        const val DIR_MODE = 0b111_000_000
        const val SOCKET_MODE = 0b110_000_000
        const val THREAD_NAME = "egress-bridge"
    }
}
