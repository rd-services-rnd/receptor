package receptor.server.hosted

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import receptor.core.gateway.GatewayReply

internal object GatewayRefusal {
    private const val TEXT = "Receptor can't take this request right now. Try again."

    fun buildFrames(id: String): List<GatewayFrame> =
        GatewayReply.buildFrames(id, HttpStatusCode.ServiceUnavailable.value, mapOf(HttpHeaders.ContentType.lowercase() to ContentType.Text.Plain.toString()), TEXT)
            .map(GatewayFrame::Text)
}
