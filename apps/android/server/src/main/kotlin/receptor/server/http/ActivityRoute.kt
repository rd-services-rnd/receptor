package receptor.server.http

import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import kotlinx.serialization.json.JsonObject
import receptor.core.FailureRecorder
import receptor.core.ReceptorJson
import receptor.core.audit.ActivityPage
import receptor.core.audit.ActivityPageRequest

private const val UNREADABLE_PAGE_TEXT = "This Activity page request can't be read."

internal suspend fun answerActivity(
    readActivityPage: suspend (ActivityPageRequest) -> ActivityPage,
    recordInputFailure: FailureRecorder,
    exchange: HttpExchange,
) {
    val query = exchange.queryParameters()
    val request = runCatching { ActivityPageRequest.parse(query[ActivityPageRequest.BEFORE], query[ActivityPageRequest.LIMIT]) }.getOrElse {
        recordInputFailure("Invalid Activity page request")
        return exchange.respond(HttpReply.Text(HttpStatusCode.BadRequest.value, ContentType.Text.Plain.toString(), UNREADABLE_PAGE_TEXT, NO_STORE_HEADERS))
    }
    val page = ReceptorJson.encodeToJsonElement(ActivityPage.serializer(), readActivityPage(request)) as JsonObject
    exchange.respond(HttpReply.Json(HttpStatusCode.OK.value, page, NO_STORE_HEADERS))
}
