package app.receptor.module.screen

import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import receptor.core.catchAndRecordFailureRethrowingCancellation
import receptor.core.catchAndRecordFailure

internal object PngPipe {
    fun open(scope: CoroutineScope, png: ByteArray, deadlineMs: Long): ParcelFileDescriptor {
        val (source, sink) = ParcelFileDescriptor.createPipe()
        val copy = scope.launch(Dispatchers.IO) {
            ScreenLog::recordFailure.catchAndRecordFailureRethrowingCancellation("Screen module PNG transfer failed") {
                val fd = sink.fileDescriptor
                val flags = Os.fcntlInt(fd, OsConstants.F_GETFL, 0)
                Os.fcntlInt(fd, OsConstants.F_SETFL, flags or OsConstants.O_NONBLOCK)
                val poll = arrayOf(StructPollfd().apply {
                    this.fd = fd
                    events = OsConstants.POLLOUT.toShort()
                })
                var offset = 0
                while (offset < png.size) {
                    ensureActive()
                    val pollBudgetMs = deadlineMs - SystemClock.elapsedRealtime()
                    check(pollBudgetMs > 0)
                    if (Os.poll(poll, minOf(pollBudgetMs, POLL_INTERVAL_MS).toInt()) == 0) continue
                    offset += Os.write(fd, png, offset, minOf(BUFFER_BYTES, png.size - offset))
                }
            }
        }
        copy.invokeOnCompletion {
            ScreenLog::recordFailure.catchAndRecordFailure("Screen module PNG pipe close failed") { sink.close() }
        }
        return source
    }

    private const val BUFFER_BYTES = 16_384
    private const val POLL_INTERVAL_MS = 100L
}
