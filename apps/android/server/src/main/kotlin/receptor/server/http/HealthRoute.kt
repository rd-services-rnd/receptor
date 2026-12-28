package receptor.server.http

import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import receptor.core.FailureRecorder
import receptor.core.connection.ConnectionHealthPage

private const val UNREADABLE_HEALTH_TEXT = "This connection health request takes no query."

internal suspend fun answerHealth(
    readConnectionHealth: suspend () -> ConnectionHealthPage,
    recordInputFailure: FailureRecorder,
    exchange: HttpExchange,
) {
    if (exchange.queryParameters().isNotEmpty()) {
        recordInputFailure("Invalid connection health request")
        return exchange.respond(HttpReply.Text(HttpStatusCode.BadRequest.value, ContentType.Text.Plain.toString(), UNREADABLE_HEALTH_TEXT, NO_STORE_HEADERS))
    }
    exchange.respond(HttpReply.Json(HttpStatusCode.OK.value, readConnectionHealth().toJson(), NO_STORE_HEADERS))
}
