package receptor.server.hosted

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import receptor.core.FailureRecorder
import receptor.core.connection.HostedKind
import receptor.core.connection.NetworkSignal
import receptor.core.gateway.GatewaySignIn
import receptor.core.gateway.HostedEnrolmentStore
import receptor.core.gateway.PhoneSocketHeaders
import receptor.server.broker.BrokerCalls
import receptor.server.http.HttpConfig
import receptor.server.update.UpdateFeedWatch

class PublicAddressStarter(
    private val readSettings: () -> HostedSettings,
    private val store: HostedEnrolmentStore,
    private val brokerCalls: BrokerCalls,
    val updates: UpdateFeedWatch,
    private val scope: CoroutineScope,
    private val networkSignals: () -> Flow<NetworkSignal>,
    private val socketHeaders: () -> PhoneSocketHeaders,
    private val recordFailure: FailureRecorder,
    private val onHostedLinkStarting: (HostedLink) -> Unit,
) {
    var hosted: HostedLink? = null
        private set
    var gatewayBase: String? = null
        private set
    var activeSettings: HostedSettings? = null
        private set

    fun start(config: HttpConfig?) {
        val settings = readSettings()
        activeSettings = settings
        when (val kind = HostedKind.parse(settings.hostedKind, settings.gatewayUrl, recordFailure)) {
            is HostedKind.Gateway -> startGateway(settings, kind.base, config)
            HostedKind.Off -> Unit
            HostedKind.Unusable -> recordFailure("Hosted kind unusable, so no address starts")
        }
    }

    fun stop() {
        updates.stop()
        hosted?.stop()
        hosted = null
        gatewayBase = null
        activeSettings = null
    }

    private fun startGateway(settings: HostedSettings, base: String, config: HttpConfig?) {
        config ?: return recordFailure("Gateway start without a server, so no address starts")
        val gateway = GatewayLink(
            config,
            base,
            scope,
            brokerCalls::reportUsageLimit,
            brokerCalls::readActivityPage,
            brokerCalls::readConnectionHealth,
            brokerCalls::applyNarrowing,
            recordFailure,
        )
        val signIn = HostedEnrolPass.ofSignIn(GatewaySignIn.parseStored(settings.gatewaySignIn, recordFailure))
        val link = HostedLink(
            settings.control, signIn, store, gateway, scope, recordFailure,
            networkSignals = networkSignals(), socketHeaders = socketHeaders(),
        )
        hosted = link
        gatewayBase = base
        onHostedLinkStarting(link)
        updates.start(link)
        link.start()
    }
}
