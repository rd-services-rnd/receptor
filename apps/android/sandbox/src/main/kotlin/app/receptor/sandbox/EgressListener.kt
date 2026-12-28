package app.receptor.sandbox

import java.io.Closeable

internal class EgressListener<T : Closeable>(val server: T, private val owner: Closeable) : Closeable {
    override fun close() {
        var firstFailure: Throwable? = null
        try {
            server.close()
        } catch (e: Throwable) {
            firstFailure = e
        }
        try {
            owner.close()
        } catch (e: Throwable) {
            if (firstFailure == null) firstFailure = e else firstFailure.addSuppressed(e)
        }
        firstFailure?.let { throw it }
    }
}
