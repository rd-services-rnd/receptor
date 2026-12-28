package receptor.server.http

import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.contentCharset
import io.ktor.server.request.contentLength
import io.ktor.server.request.receiveChannel
import io.ktor.server.response.respondText
import io.ktor.utils.io.readRemaining
import kotlinx.io.readByteArray
import receptor.core.http.BodyLimit

internal sealed interface ReceivedBody {
    data class Text(val value: String) : ReceivedBody
    data object TooLarge : ReceivedBody
}

internal suspend fun ApplicationCall.receiveTextWithin(limit: BodyLimit): ReceivedBody {
    val declaredBytes = request.contentLength()
    if (declaredBytes != null && declaredBytes > limit.maxBytes) return ReceivedBody.TooLarge
    val bytes = receiveChannel().readRemaining(limit.maxBytes + 1).readByteArray()
    if (bytes.size > limit.maxBytes) return ReceivedBody.TooLarge
    return ReceivedBody.Text(bytes.toString(request.contentCharset() ?: Charsets.UTF_8))
}

internal const val TOO_LARGE_TEXT = "Too large"

internal suspend fun ApplicationCall.respondTooLarge() = respondText(TOO_LARGE_TEXT, status = HttpStatusCode.PayloadTooLarge)
