package receptor.server.files

import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import receptor.core.files.FileSize
import receptor.server.http.HttpExchange
import receptor.server.http.HttpReply
import receptor.server.http.PLAIN_TEXT
import receptor.server.http.ReferrerPolicy
import receptor.server.http.buildPage
import receptor.shell.FileTrees
import java.io.File
import java.util.concurrent.ConcurrentHashMap

private const val SHARE_GONE_TEXT = "This link has expired or never existed.\n"
private const val SHARED_FILE_MISSING_TEXT = "The shared file is no longer there.\n"
private const val UPLOAD_GONE_TEXT = "This upload link has expired or has been used.\n"
private const val UPLOAD_IN_PROGRESS_TEXT = "This upload link is already receiving a file. Try again when it finishes.\n"
private const val LINK_GONE_TITLE = "Can't open this link"
private const val LINK_GONE_MESSAGE = "Ask the person who sent it for a new one."
private const val NO_FILE_TEXT = "No file in the request.\n"
private const val UPLOAD_PAGE_FORM = "</p><form method=\"post\" enctype=\"multipart/form-data\"><input type=\"file\" name=\"file\" required> <button>Send</button></form><p>The link works once."
private const val UPLOAD_PAGE_POLICY = "default-src 'none'; style-src 'unsafe-inline'; form-action 'self'"
private const val HTML_ACCEPT = "text/html"

internal suspend fun answerShare(links: FileLinks, token: String, exchange: FileExchange) {
    val shared = links.peekShare(token) ?: return respondShareLinkGone(exchange)
    val download = openDownload(links, shared) ?: return respondLinkGone(exchange, HttpStatusCode.Gone, SHARED_FILE_MISSING_TEXT)
    val isClaimed = try {
        links.claimShare(token) == shared
    } catch (e: Exception) {
        download.close()
        throw e
    }
    if (!isClaimed) {
        download.close()
        return respondShareLinkGone(exchange)
    }
    exchange.respondDownload(download)
}

private suspend fun openDownload(links: FileLinks, shared: SharedFile): Download? {
    val file = File(shared.path)
    val slot = shared.sandbox ?: return when {
        file.isFile -> Download.WholeFile(file)
        file.isDirectory -> Download.ZippedFolder(file)
        else -> null
    }
    return links.sandboxFiles?.open(slot, shared.path)?.let { Download.SandboxFile(file.name, it) }
}

internal suspend fun answerUploadPage(links: FileLinks, token: String, exchange: FileExchange) {
    links.peekUpload(token) ?: return exchange.respond(buildLinkGonePage(HttpStatusCode.NotFound))
    val limit = exchange.uploadLimitBytes?.let { " ${FileSize.toUploadLimitText(it)}" }.orEmpty()
    exchange.respond(buildPage(200, "Send a file to the phone", UPLOAD_PAGE_FORM + limit, referrerPolicy = ReferrerPolicy.SAME_ORIGIN, contentSecurityPolicy = UPLOAD_PAGE_POLICY))
}

private val receivingTokens = ConcurrentHashMap.newKeySet<String>()

internal suspend fun answerUpload(links: FileLinks, token: String, pathName: String?, exchange: FileExchange) {
    if (!receivingTokens.add(token)) return exchange.respond(plainText(HttpStatusCode.Conflict, UPLOAD_IN_PROGRESS_TEXT))
    try {
        receiveUpload(links, token, pathName, exchange)
    } finally {
        receivingTokens.remove(token)
    }
}

private suspend fun receiveUpload(links: FileLinks, token: String, pathName: String?, exchange: FileExchange) {
    val target = links.peekUpload(token) ?: return respondUploadLinkGone(exchange)
    val sandboxFiles = links.sandboxFiles
    if (target.sandbox != null && sandboxFiles == null) return respondUploadLinkGone(exchange)
    val folder = if (target.sandbox == null) File(target.dir).apply { mkdirs() } else checkNotNull(sandboxFiles).createStagingFolder()
    try {
        val saved = receiveFiles(folder, target.maxBytes, pathName, exchange)
        if (saved.isEmpty()) return exchange.respond(plainText(HttpStatusCode.BadRequest, NO_FILE_TEXT))
        val sandbox = target.sandbox
        val delivered = if (sandbox == null) claimLocalUpload(links, token, target, saved) else {
            checkNotNull(sandboxFiles).deliver(sandbox, target.dir, saved) { links.claimUpload(token) == target }
        } ?: return respondUploadLinkGone(exchange)
        delivered.forEach { (path, n) -> links.uploaded(token, path, n) }
        if (isBrowser(exchange)) {
            exchange.respond(buildPage(200, "Sent", "The phone has the file. You can close this page."))
        } else {
            exchange.respond(plainText(HttpStatusCode.OK, "ok ${delivered.joinToString(" ") { File(it.first).name }}\n"))
        }
    } finally {
        if (target.sandbox != null) FileTrees.deleteWithoutFollowingLinks(folder.toPath())
    }
}

private suspend fun claimLocalUpload(links: FileLinks, token: String, target: UploadTarget, saved: List<Pair<File, Long>>): List<Pair<String, Long>>? {
    var isClaimed = false
    try {
        isClaimed = links.claimUpload(token) == target
        return if (isClaimed) saved.map { (file, bytes) -> file.absolutePath to bytes } else null
    } finally {
        if (!isClaimed) deleteFiles(saved.map { it.first })
    }
}

private suspend fun respondShareLinkGone(exchange: HttpExchange) = respondLinkGone(exchange, HttpStatusCode.NotFound, SHARE_GONE_TEXT)

private suspend fun respondUploadLinkGone(exchange: HttpExchange) = respondLinkGone(exchange, HttpStatusCode.NotFound, UPLOAD_GONE_TEXT)

private suspend fun respondLinkGone(exchange: HttpExchange, status: HttpStatusCode, plainBody: String) =
    exchange.respond(if (isBrowser(exchange)) buildLinkGonePage(status) else plainText(status, plainBody))

private fun buildLinkGonePage(status: HttpStatusCode) = buildPage(status.value, LINK_GONE_TITLE, LINK_GONE_MESSAGE)

private fun isBrowser(exchange: HttpExchange) = exchange.header(HttpHeaders.Accept)?.contains(HTML_ACCEPT) == true

private fun plainText(status: HttpStatusCode, body: String) = HttpReply.Text(status.value, PLAIN_TEXT, body)
