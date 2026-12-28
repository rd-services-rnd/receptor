package receptor.server.broker

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import receptor.core.wire.BrokerMethod

fun interface BrokerTransport {
    suspend fun rpc(method: BrokerMethod, params: JsonObject, timeoutMs: Int): JsonElement

    suspend fun rpc(method: BrokerMethod, params: JsonObject): JsonElement = rpc(method, params, DEFAULT_TIMEOUT_MS)

    companion object {
        const val DEFAULT_TIMEOUT_MS = 30_000
    }
}
