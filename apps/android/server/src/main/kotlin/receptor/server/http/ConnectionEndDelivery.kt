package receptor.server.http

import kotlinx.serialization.json.JsonObject
import receptor.core.FailureRecorder
import receptor.core.catchAndRecordFailure
import receptor.core.catchAndRecordFailureRethrowingCancellation
import receptor.core.remote.ConnectionRef
import receptor.core.wire.ConnectionReport
import java.util.concurrent.ConcurrentHashMap

internal class ConnectionEndDelivery(private val recordFailure: FailureRecorder) {
    private val sent = ConcurrentHashMap.newKeySet<ConnectionRef>()

    fun listSent() = sent.toSet()

    suspend fun send(reply: JsonObject, reported: Set<ConnectionRef>, write: suspend (ConnectionRef) -> Boolean) {
        sent.removeAll(reported)
        val pending = recordFailure.catchAndRecordFailure("Malformed ended connection refs") {
            ConnectionReport.ENDED.parse(reply)
        }.getOrNull() ?: return
        for (ref in pending) {
            recordFailure.catchAndRecordFailureRethrowingCancellation("Could not send ended connection ref") {
                if (write(ref)) sent.add(ref)
            }
        }
    }
}
