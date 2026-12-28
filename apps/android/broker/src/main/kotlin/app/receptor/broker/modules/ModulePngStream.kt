package app.receptor.broker.modules

import android.os.SystemClock
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import receptor.core.modules.screen.ScreenLimits
import java.io.ByteArrayOutputStream
import java.io.FileDescriptor

internal object ModulePngStream {
    private const val BUFFER_BYTES = 16_384
    private const val POLL_INTERVAL_MS = 100L

    suspend fun read(fd: FileDescriptor, deadlineMs: Long): ByteArray {
        val flags = Os.fcntlInt(fd, OsConstants.F_GETFL, 0)
        Os.fcntlInt(fd, OsConstants.F_SETFL, flags or OsConstants.O_NONBLOCK)
        val poll = arrayOf(StructPollfd().apply {
            this.fd = fd
            events = OsConstants.POLLIN.toShort()
        })
        val buffer = ByteArray(BUFFER_BYTES)
        val output = ByteArrayOutputStream()
        while (true) {
            currentCoroutineContext().ensureActive()
            val pollBudgetMs = deadlineMs - SystemClock.elapsedRealtime()
            check(pollBudgetMs > 0)
            if (Os.poll(poll, minOf(pollBudgetMs, POLL_INTERVAL_MS).toInt()) == 0) continue
            val count = Os.read(fd, buffer, 0, buffer.size)
            if (count == 0) return output.toByteArray()
            check(output.size() + count <= ScreenLimits.PNG_MAX_BYTES)
            output.write(buffer, 0, count)
        }
    }
}
