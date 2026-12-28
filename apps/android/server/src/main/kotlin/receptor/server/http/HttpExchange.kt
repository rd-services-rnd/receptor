package receptor.server.http

import kotlinx.serialization.json.JsonObject
import receptor.core.http.BodyLimit
import receptor.core.auth.SignInSource

internal interface HttpExchange {
    fun header(name: String): String?
    fun queryParameters(): Map<String, String>
    fun source(): SignInSource
    suspend fun receiveBody(limit: BodyLimit): ReceivedBody
    suspend fun respond(reply: HttpReply)
    suspend fun respondEventStream(write: suspend (send: suspend (JsonObject) -> Unit) -> Unit)
}
