package receptor.server.http

import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import kotlinx.serialization.json.JsonObject
import receptor.core.FailureRecorder
import receptor.core.ReceptorJson
import receptor.core.http.BodyLimit
import receptor.core.remote.NarrowResult
import receptor.core.remote.SignedNarrowing
import receptor.core.wire.BrokerRequest
import receptor.server.hosted.EnrolledPhone

private const val UNREADABLE_NARROWING_TEXT = "This narrowing can't be read."

internal suspend fun answerNarrow(
    applyNarrowing: suspend (BrokerRequest.Narrow) -> NarrowResult,
    phone: EnrolledPhone,
    recordInputFailure: FailureRecorder,
    exchange: HttpExchange,
) {
    val body = when (val received = exchange.receiveBody(BodyLimit.NARROW)) {
        is ReceivedBody.Text -> received.value
        ReceivedBody.TooLarge -> return exchange.respond(HttpReply.TooLarge)
    }
    val signed = runCatching { SignedNarrowing.parse(ReceptorJson.parseToJsonElement(body) as JsonObject) }.getOrElse {
        recordInputFailure("Invalid remote narrowing")
        return exchange.respond(HttpReply.Text(HttpStatusCode.BadRequest.value, ContentType.Text.Plain.toString(), UNREADABLE_NARROWING_TEXT, NO_STORE_HEADERS))
    }
    val result = when (phone) {
        is EnrolledPhone.Known -> applyNarrowing(BrokerRequest.Narrow(phone.id, signed))
        EnrolledPhone.Unreadable -> {
            recordInputFailure("Remote narrowing refused: enrolled phone id unreadable")
            NarrowResult.REFUSED
        }
    }
    exchange.respond(HttpReply.Json(HttpStatusCode.OK.value, result.toWire(), NO_STORE_HEADERS))
}
