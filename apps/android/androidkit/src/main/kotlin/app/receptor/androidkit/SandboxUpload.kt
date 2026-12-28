package app.receptor.androidkit

import android.os.ParcelFileDescriptor
import receptor.core.FailureRecorder
import receptor.core.runOrLetRecorderHandleFailure
import java.io.OutputStream

fun <T> SandboxClient.Answer.openUpload(
    recordFailure: FailureRecorder,
    discard: suspend (ParcelFileDescriptor) -> Boolean,
    create: (OutputStream, suspend () -> Unit, () -> Unit) -> T,
): T? {
    val opened = fd ?: return null
    try {
        val output = ParcelFileDescriptor.AutoCloseOutputStream(opened.dup())
        return create(output, {
            if (!discard(opened)) recordFailure("Sandbox upload could not be discarded")
        }, {
            recordFailure.runOrLetRecorderHandleFailure("Sandbox upload output close failed") { output.close() }
            recordFailure.runOrLetRecorderHandleFailure("Sandbox upload descriptor close failed") { opened.close() }
        })
    } catch (e: Exception) {
        opened.close()
        throw e
    }
}
