package receptor.server.files

import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingContext
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import receptor.core.wire.FileReply
import receptor.core.files.FrontHome
import receptor.server.http.KtorHttpExchange

data class SharedFile(val path: String, val sandbox: FileReply.Sandbox? = null, val frontHome: FrontHome? = null)

data class UploadTarget(val dir: String, val maxBytes: Long, val sandbox: FileReply.Sandbox? = null, val frontHome: FrontHome? = null)

interface FileLinks {
    val sandboxFiles: SandboxLinkFiles? get() = null

    suspend fun peekShare(token: String): SharedFile?

    suspend fun claimShare(token: String): SharedFile?

    suspend fun peekUpload(token: String): UploadTarget?

    suspend fun claimUpload(token: String): UploadTarget?

    suspend fun uploaded(token: String, path: String, bytes: Long)
}

internal fun Route.fileRoutes(
    toExchange: ApplicationCall.() -> FileExchange = { KtorHttpExchange(this) },
    findLinks: ApplicationCall.() -> FileLinks?,
) {
    get(FileLinkRoute.DOWNLOAD.template) { withFileLinks(findLinks) { links -> answerShare(links, call.parameters[FileLinkParameter.TOKEN]!!, call.toExchange()) } }
    get(FileLinkRoute.UPLOAD_PAGE.template) { withFileLinks(findLinks) { links -> answerUploadPage(links, call.parameters[FileLinkParameter.TOKEN]!!, call.toExchange()) } }
    post(FileLinkRoute.UPLOAD_POST.template) { withFileLinks(findLinks) { links -> answerUpload(links, call.parameters[FileLinkParameter.TOKEN]!!, call.parameters[FileLinkParameter.NAME], call.toExchange()) } }
    put(FileLinkRoute.UPLOAD_PUT.template) { withFileLinks(findLinks) { links -> answerUpload(links, call.parameters[FileLinkParameter.TOKEN]!!, call.parameters[FileLinkParameter.NAME], call.toExchange()) } }
}

private suspend fun RoutingContext.withFileLinks(findLinks: ApplicationCall.() -> FileLinks?, answer: suspend (FileLinks) -> Unit) {
    val links = call.findLinks() ?: return call.respond(HttpStatusCode.NotFound)
    answer(links)
}
