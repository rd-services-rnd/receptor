package receptor.server.update

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.launch
import receptor.core.FailureRecorder
import receptor.core.catchAndRecordFailureRethrowingCancellation
import receptor.core.wire.BrokerMethod
import receptor.server.broker.BrokerTransport
import receptor.server.hosted.HostedLink

class UpdateFeedWatch(
    private val scope: CoroutineScope,
    private val transport: BrokerTransport,
    private val recordFailure: FailureRecorder,
) {
    private var job: Job? = null

    fun start(link: HostedLink) {
        stop()
        val client = UpdateFeedClient(link, recordFailure)
        job = scope.launch {
            link.state.filterIsInstance<HostedLink.State.Asleep>().collect { reportLatest(client) }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    private suspend fun reportLatest(client: UpdateFeedClient) {
        val result = client.findLatest()
        recordFailure.catchAndRecordFailureRethrowingCancellation("Update feed report failed") {
            transport.rpc(BrokerMethod.UPDATE_FEED, result.toWire())
        }
    }
}
