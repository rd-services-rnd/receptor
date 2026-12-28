package receptor.server.files

import io.ktor.client.request.forms.MultiPartFormDataContent
import io.ktor.client.request.forms.formData
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.content.TextContent
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UploadBoundaryTest {
    @Test fun rawUploadsKeepNamePrecedenceBytesAndResponseChoice() = testApplication {
        val root = Files.createTempDirectory("upload-boundary").toFile()
        val claims = mutableListOf<String>()
        val saved = mutableListOf<Triple<String, String, Long>>()
        val links = object : FileLinks {
            override suspend fun peekShare(token: String): SharedFile? = null
            override suspend fun claimShare(token: String): SharedFile? = null
            override suspend fun peekUpload(token: String) = UploadTarget(root.path, 1000)
            override suspend fun claimUpload(token: String): UploadTarget { claims += token; return UploadTarget(root.path, 1000) }
            override suspend fun uploaded(token: String, path: String, bytes: Long) { saved += Triple(token, path, bytes) }
        }
        application { routing { fileRoutes { links } } }
        try {
            for ((path, expected, accept) in listOf(
                Triple("/u/one/route.txt?name=query.txt", "query.txt", "application/json"),
                Triple("/u/two?name=..%2F..%2Fphoto.jpg", "photo.jpg", "text/html"),
                Triple("/u/three?name=.photo.jpg", "photo-1.jpg", "TEXT/HTML"),
                Triple("/u/four?name=a%3Fb.txt", "a_b.txt", "application/json, text/html;q=0"),
                Triple("/u/five?name=%E9%9B%AA.txt", "雪.txt", "application/json"),
            )) {
                val response = client.put(path) { header(HttpHeaders.Accept, accept); setBody(byteArrayOf(0, 1, -1)) }
                assertEquals(200, response.status.value)
                assertEquals(expected, File(saved.last().second).name)
                assertEquals(listOf<Byte>(0, 1, -1), File(saved.last().second).readBytes().toList())
                assertEquals(3, saved.last().third)
                if (accept.contains("text/html")) assertTrue(response.bodyAsText().contains("The phone has the file."))
                else assertEquals("ok $expected\n", response.bodyAsText())
            }
            assertEquals(listOf("one", "two", "three", "four", "five"), claims)
        } finally { root.deleteRecursively() }
    }

    @Test fun multipartSharesOneLimitAndClaimsOnlyAfterAFileIsSaved() = testApplication {
        val root = Files.createTempDirectory("upload-multipart").toFile()
        val links = OneTimeUploadLinks(root, maxBytes = 6)
        val trace = links.trace
        application { routing { fileRoutes { links } } }
        fun body(vararg names: String) = MultiPartFormDataContent(formData {
            for (name in names) append("file", byteArrayOf(1, 2, 3), Headers.build {
                append(HttpHeaders.ContentDisposition, "filename=\"$name\"")
            })
        })
        try {
            val many = client.post("/u/many") { setBody(body("a.txt", "a.txt")) }
            assertEquals(200, many.status.value, many.bodyAsText())
            assertEquals("ok a.txt a-1.txt\n", many.bodyAsText())
            assertEquals(listOf("claim:many", "uploaded:many:a.txt:3", "uploaded:many:a-1.txt:3"), trace)
            val empty = client.post("/u/empty") { setBody(MultiPartFormDataContent(formData { append("field", "x") })) }
            assertEquals(400, empty.status.value)
            assertEquals("No file in the request.\n", empty.bodyAsText())
            assertEquals(200, client.put("/u/empty/name.txt") { setBody("x") }.status.value, "a request with no file leaves the link open")
            assertEquals(404, client.put("/u/empty/again.txt") { setBody("x") }.status.value)
            val large = client.put("/u/large/large.txt") { setBody("1234567") }
            assertEquals(500, large.status.value)
            assertFalse(File(root, "large.txt").exists())
            val together = client.post("/u/large") { setBody(body("b.txt", "b.txt", "b.txt")) }
            assertEquals(500, together.status.value)
            assertFalse(root.list().orEmpty().any { it.startsWith("b") }, "an upload over the limit leaves no file behind")
            assertTrue(trace.none { it.startsWith("uploaded:large") || it == "claim:large" })
            assertEquals(200, client.get("/u/large").status.value, "a refused upload leaves the link open")
        } finally { root.deleteRecursively() }
    }

    @Test fun aLinkReceivesOneUploadAtATime() = testApplication {
        val root = Files.createTempDirectory("upload-together").toFile()
        val firstArrived = CompletableDeferred<Unit>()
        val secondAnswered = CompletableDeferred<Unit>()
        val once = OneTimeUploadLinks(root, maxBytes = 1000)
        val links = object : FileLinks by once {
            override suspend fun claimUpload(token: String): UploadTarget? {
                firstArrived.complete(Unit)
                secondAnswered.await()
                return once.claimUpload(token)
            }
        }
        application { routing { fileRoutes { links } } }
        try {
            coroutineScope {
                val first = async { client.put("/u/one/a.txt") { setBody("a") }.status.value }
                firstArrived.await()
                assertEquals(409, client.put("/u/one/b.txt") { setBody("b") }.status.value)
                secondAnswered.complete(Unit)
                assertEquals(200, first.await())
            }
            assertEquals(listOf("a.txt"), root.list().orEmpty().toList())
        } finally { root.deleteRecursively() }
    }

    @Test fun aFormSentWithNoFileChosenSavesNothingAndLeavesTheLinkOpen() = testApplication {
        val root = Files.createTempDirectory("upload-no-file").toFile()
        val links = OneTimeUploadLinks(root, maxBytes = 1000)
        application { routing { fileRoutes { links } } }
        try {
            val response = client.post("/u/form") {
                header(HttpHeaders.Accept, "text/html")
                setBody(buildBrowserFormBody(fileName = "", content = ""))
            }
            assertEquals(400, response.status.value)
            assertEquals("No file in the request.\n", response.bodyAsText())
            assertEquals(emptyList(), root.list().orEmpty().toList())
            assertEquals(emptyList(), links.trace)
            val page = client.get("/u/form")
            assertEquals(200, page.status.value, "the link still opens its page")
            assertTrue(page.bodyAsText().contains("<input type=\"file\" name=\"file\" required>"))
        } finally { root.deleteRecursively() }
    }

    @Test fun aChosenEmptyFileStillUploadsAndSpendsTheLink() = testApplication {
        val root = Files.createTempDirectory("upload-empty-file").toFile()
        val links = OneTimeUploadLinks(root, maxBytes = 1000)
        application { routing { fileRoutes { links } } }
        try {
            val response = client.post("/u/form") { setBody(buildBrowserFormBody(fileName = "empty.txt", content = "")) }
            assertEquals(200, response.status.value)
            assertEquals("ok empty.txt\n", response.bodyAsText())
            assertEquals(listOf("empty.txt"), root.list().orEmpty().toList())
            assertEquals(0, File(root, "empty.txt").length())
            assertEquals(listOf("claim:form", "uploaded:form:empty.txt:0"), links.trace)
            assertEquals(404, client.get("/u/form").status.value, "the link works once")
        } finally { root.deleteRecursively() }
    }
}

private const val FORM_BOUNDARY = "----ReceptorFormBoundary"

private fun buildBrowserFormBody(fileName: String, content: String) = TextContent(
    "--$FORM_BOUNDARY\r\n" +
        "Content-Disposition: form-data; name=\"file\"; filename=\"$fileName\"\r\n" +
        "Content-Type: application/octet-stream\r\n\r\n" +
        "$content\r\n" +
        "--$FORM_BOUNDARY--\r\n",
    ContentType.MultiPart.FormData.withParameter("boundary", FORM_BOUNDARY),
)

private class OneTimeUploadLinks(private val root: File, private val maxBytes: Long) : FileLinks {
    private val used = mutableSetOf<String>()
    val trace = mutableListOf<String>()

    override suspend fun peekShare(token: String): SharedFile? = null
    override suspend fun claimShare(token: String): SharedFile? = null
    override suspend fun peekUpload(token: String) = if (token !in used) UploadTarget(root.path, maxBytes) else null
    override suspend fun claimUpload(token: String): UploadTarget? {
        trace += "claim:$token"
        return peekUpload(token)?.also { used += token }
    }
    override suspend fun uploaded(token: String, path: String, bytes: Long) { trace += "uploaded:$token:${File(path).name}:$bytes" }
}
