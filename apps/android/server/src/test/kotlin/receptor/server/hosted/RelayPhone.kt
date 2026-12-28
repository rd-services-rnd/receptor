package receptor.server.hosted

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import receptor.core.FailureRecorder
import receptor.core.auth.ClientMetadataBody
import receptor.core.catchAndRecordFailureRethrowingCancellation
import receptor.core.remote.NarrowResult
import receptor.core.wire.BrokerRequest
import receptor.server.http.HttpConfig
import receptor.server.http.testHosts
import java.io.File
import java.net.URI

internal class RelayPhone(
    private val settings: RelayPhoneSettings,
    home: File,
    private val client: HttpClient,
    private val scope: CoroutineScope,
    private val report: (RelayPhoneEvent) -> Unit,
    private val recordFailure: FailureRecorder,
    private val afterReplyDelayMs: Long = AFTER_REPLY_DELAY_MS,
) {
    private val broker = RelayPhoneBroker(settings.narrowKey, report, recordFailure)
    private val store = MemoryHostedStore(settings.enrolment)
    private val config = HttpConfig(
        buildTestMcpServer(home, scope, broker, broker), broker.auth, recordInputFailure = recordFailure,
        allowedHosts = { testHosts() }, fetchClientMetadata = ::fetchClientDocument, deviceSetBroker = broker.deviceSets,
    )
    private var link: HostedLink? = null
    private var watcher: Job? = null
    private var isOnline = false
    private var isLinked: Boolean? = null

    fun run(command: RelayPhoneCommand) = when (command) {
        RelayPhoneCommand.APPROVE -> broker.answerRequests(RelayPhoneBroker.OwnerAnswer.APPROVE)
        RelayPhoneCommand.DECLINE -> broker.answerRequests(RelayPhoneBroker.OwnerAnswer.DECLINE)
        RelayPhoneCommand.HOLD -> broker.answerRequests(RelayPhoneBroker.OwnerAnswer.HOLD)
        RelayPhoneCommand.CONNECTIONS -> report(RelayPhoneEvent.Connections(broker.listRefs()))
        RelayPhoneCommand.ONLINE -> goOnline()
        RelayPhoneCommand.OFFLINE, RelayPhoneCommand.QUIT -> goOffline()
    }

    @Synchronized
    private fun goOnline() {
        broker.resume()
        if (link != null) return
        val gateway = GatewayLink(
            config, settings.gateway, scope, reportUsageLimit = {}, broker::readActivityPage, broker::readConnectionHealth, ::applyNarrowing, recordFailure,
        )
        val next = HostedLink(settings.control, HostedEnrolPass.None, store, gateway, scope, recordFailure, client, socketHeaders = settings.socketHeaders)
        link = next
        watcher = scope.launch { next.state.collect { onState(next, it) } }
        next.start()
    }

    @Synchronized
    private fun goOffline() {
        watcher?.cancel()
        link?.stop()
        link = null
        reportOffline()
    }

    @Synchronized
    private fun onState(source: HostedLink, state: HostedLink.State) {
        if (source !== link) return
        when (state) {
            is HostedLink.State.Asleep -> reportOnline(source, state)
            HostedLink.State.GivenUp -> {
                reportOffline()
                report(RelayPhoneEvent.Removed)
            }
            is HostedLink.State.Failed, HostedLink.State.Connecting, HostedLink.State.Off -> reportOffline()
        }
    }

    private fun reportOnline(source: HostedLink, state: HostedLink.State.Asleep) {
        if (!isOnline) {
            isOnline = true
            report(RelayPhoneEvent.Online)
            scope.launch { sendEndedConnections(source) }
        }
        if (isLinked != state.isLinked) {
            isLinked = state.isLinked
            report(RelayPhoneEvent.Owner(state.isLinked))
        }
    }

    private fun reportOffline() {
        if (!isOnline) return
        isOnline = false
        isLinked = null
        report(RelayPhoneEvent.Offline)
    }

    private suspend fun applyNarrowing(request: BrokerRequest.Narrow): NarrowResult = broker.verifyAndApply(request).also {
        scope.launch {
            delay(afterReplyDelayMs)
            if (broker.isPaused) goOffline() else findLink()?.let { sendEndedConnections(it) }
        }
    }

    @Synchronized
    private fun findLink(): HostedLink? = link

    private suspend fun sendEndedConnections(source: HostedLink) {
        recordFailure.catchAndRecordFailureRethrowingCancellation("Relay phone could not send ended connections") {
            for (ref in broker.auth.acknowledgeAndListEnded(emptySet())) {
                if (source.sendConnectionEnded(ref)) broker.auth.acknowledgeAndListEnded(setOf(ref))
            }
        }
    }

    private suspend fun fetchClientDocument(url: String): JsonObject? =
        settings.clientDocuments[url] ?: if (URI(url).host == settings.gatewayHost) fetchFromRelay(URI(url)) else null

    private suspend fun fetchFromRelay(document: URI): JsonObject? =
        recordFailure.catchAndRecordFailureRethrowingCancellation("Relay phone could not fetch a client document") {
            val relay = settings.controlUri
            val address = URI(relay.scheme, null, document.host, relay.port, document.path, document.query, null).toString()
            val body = client.get(address) { header(HttpHeaders.Host, document.rawAuthority) }.bodyAsText()
            (ClientMetadataBody.parse(body, recordFailure) as? ClientMetadataBody.Document)?.metadata
        }.getOrNull()

    private companion object {
        const val AFTER_REPLY_DELAY_MS = 2_000L
    }
}
