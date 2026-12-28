package receptor.server.http

import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import receptor.core.ReceptorJson
import io.ktor.http.ContentType
import io.ktor.http.withCharset
import kotlinx.serialization.json.JsonObject

internal sealed interface HttpReply {
    data class Json(val status: Int, val body: JsonObject, val headers: Map<String, String> = emptyMap()) : HttpReply
    data class Text(val status: Int, val contentType: String, val body: String, val headers: Map<String, String> = emptyMap()) : HttpReply
    data class Redirect(val location: String, val headers: Map<String, String> = emptyMap()) : HttpReply
    data class Empty(val status: Int) : HttpReply
    data object TooLarge : HttpReply
}

internal val PLAIN_TEXT: String = ContentType.Text.Plain.withCharset(Charsets.UTF_8).toString()

internal suspend fun HttpReply.sendTo(sendWhole: suspend (Int, Map<String, String>, String) -> Unit) = when (val reply = this) {
    is HttpReply.Json -> sendWhole(reply.status, reply.headers + (HttpHeaders.ContentType to ContentType.Application.Json.toString()), ReceptorJson.encodeToString(JsonObject.serializer(), reply.body))
    is HttpReply.Text -> sendWhole(reply.status, reply.headers + (HttpHeaders.ContentType to reply.contentType), reply.body)
    is HttpReply.Redirect -> sendWhole(HttpStatusCode.Found.value, reply.headers + (HttpHeaders.Location to reply.location), "")
    is HttpReply.Empty -> sendWhole(reply.status, emptyMap(), "")
    HttpReply.TooLarge -> sendWhole(HttpStatusCode.PayloadTooLarge.value, mapOf(HttpHeaders.ContentType to ContentType.Text.Plain.toString()), TOO_LARGE_TEXT)
}
