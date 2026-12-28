package app.receptor.broker.connection

import app.receptor.broker.BrokerApp
import app.receptor.broker.connection.BrokerRpc
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import receptor.core.wire.BrokerMethod
import receptor.core.wire.BrokerRequest
import receptor.server.broker.BrokerTransport
import java.io.IOException

class InProcessBrokerTransport(
    private val callRpc: suspend (BrokerRequest) -> JsonElement,
) : BrokerTransport {
    constructor(app: BrokerApp) : this(BrokerRpc(app, app.localFront)::call)

    override suspend fun rpc(method: BrokerMethod, params: JsonObject, timeoutMs: Int): JsonElement {
        val request = BrokerRequest.parse(method.key, params, app.receptor.broker.BrokerLog::recordFailure)
        return withTimeoutOrNull(timeoutMs.toLong()) { callRpc(request) }
            ?: throw IOException("Broker RPC timed out after $timeoutMs ms")
    }
}
