package receptor.server.files

import io.ktor.client.request.forms.MultiPartFormDataContent
import io.ktor.client.request.forms.formData
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.content.OutgoingContent
import io.ktor.utils.io.ByteWriteChannel
import io.ktor.utils.io.writeFully
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.JsonObject
import receptor.core.auth.AuthReply
import receptor.core.auth.Authority
import receptor.core.auth.AuthorizeReply
import receptor.core.mcp.McpServer
import receptor.core.mcp.Principal
import receptor.core.mcp.ToolContext
import receptor.core.mcp.ToolDef
import receptor.core.mcp.ToolHost
import receptor.core.mcp.ToolResult
import receptor.core.sha256
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import receptor.core.auth.SignInSource
import receptor.server.http.HttpConfig
import receptor.server.http.receptorModule
import receptor.server.http.testHosts

class UploadSizeTest {
    private val releaseApkBytes = 23_700_000
    private val mcpBodyLimitBytes = 4 * 1024 * 1024

    private val mcp = McpServer(object : ToolHost {
        override fun tools(principal: receptor.core.mcp.Principal) = emptyList<ToolDef>()
        override suspend fun call(name: String, arguments: JsonObject, context: ToolContext) = ToolResult.text("")
    }, "test", "test", { "test" }, {})

    private val signedIn = object : Authority {
        override suspend fun register(metadata: JsonObject, source: SignInSource) = error("Unexpected registration")
        override suspend fun authorize(params: Map<String, String>, clientMetadata: JsonObject?, issuer: String, resource: String, source: SignInSource): AuthorizeReply = error("Unexpected authorisation")
        override suspend fun poll(pendingId: String, issuer: String?): AuthorizeReply = error("Unexpected poll")
        override suspend fun token(form: Map<String, String>, basic: Pair<String, String>?, resource: String): AuthReply = error("Unexpected token")
        override suspend fun check(accessToken: String, resource: String) = Principal("c1", "client", "Test", "g", receptor.core.wire.ExecMode.RECEPTOR)
    }

    private class Inbox(val dir: File) : FileLinks {
        val saved = mutableListOf<Pair<String, Long>>()
        override suspend fun peekShare(token: String): SharedFile? = null
        override suspend fun claimShare(token: String): SharedFile? = null
        override suspend fun peekUpload(token: String) = UploadTarget(dir.path, 500L * 1024 * 1024)
        override suspend fun claimUpload(token: String) = peekUpload(token)
        override suspend fun uploaded(token: String, path: String, bytes: Long) { saved += path to bytes }
    }

    private fun newInboxDir(): File = Files.createTempDirectory("upload-size").toFile()

    private fun releaseSizedFile() = ByteArray(releaseApkBytes) { (it * 31 % 253).toByte() }

    @Test fun aReleaseSizedRawUploadIsSavedWholeThroughTheFullModule() = testApplication {
        val inbox = Inbox(newInboxDir())
        application { receptorModule(HttpConfig(mcp, signedIn, recordInputFailure = {}, allowedHosts = { testHosts() }, files = inbox)) }
        try {
            val data = releaseSizedFile()
            val response = client.put("/u/token/receptor.apk") { setBody(data) }
            assertEquals(200, response.status.value, response.bodyAsText())
            assertEquals(listOf(releaseApkBytes.toLong()), inbox.saved.map { it.second })
            assertContentEquals(sha256(data), sha256(File(inbox.saved.single().first).readBytes()))
        } finally {
            inbox.dir.deleteRecursively()
        }
    }

    @Test fun aReleaseSizedChunkedUploadWithNoDeclaredLengthIsSavedWhole() = testApplication {
        val inbox = Inbox(newInboxDir())
        application { receptorModule(HttpConfig(mcp, signedIn, recordInputFailure = {}, allowedHosts = { testHosts() }, files = inbox)) }
        try {
            val data = releaseSizedFile()
            val response = client.put("/u/token/receptor.apk") {
                setBody(object : OutgoingContent.WriteChannelContent() {
                    override suspend fun writeTo(channel: ByteWriteChannel) = channel.writeFully(data)
                })
            }
            assertEquals(200, response.status.value, response.bodyAsText())
            assertEquals(listOf(releaseApkBytes.toLong()), inbox.saved.map { it.second })
            assertContentEquals(sha256(data), sha256(File(inbox.saved.single().first).readBytes()))
        } finally {
            inbox.dir.deleteRecursively()
        }
    }

    @Test fun aReleaseSizedMultipartUploadIsSavedWholeThroughTheFullModule() = testApplication {
        val inbox = Inbox(newInboxDir())
        application { receptorModule(HttpConfig(mcp, signedIn, recordInputFailure = {}, allowedHosts = { testHosts() }, files = inbox)) }
        try {
            val data = releaseSizedFile()
            val form = formData {
                append("file", data, Headers.build { append(HttpHeaders.ContentDisposition, "filename=\"receptor.apk\"") })
            }
            val response = client.post("/u/token") { setBody(MultiPartFormDataContent(form)) }
            assertEquals(200, response.status.value, response.bodyAsText())
            assertEquals(listOf(releaseApkBytes.toLong()), inbox.saved.map { it.second })
            assertContentEquals(sha256(data), sha256(File(inbox.saved.single().first).readBytes()))
        } finally {
            inbox.dir.deleteRecursively()
        }
    }

    @Test fun mcpStillRefusesABodyOverItsLimit() = testApplication {
        application { receptorModule(HttpConfig(mcp, signedIn, recordInputFailure = {}, allowedHosts = { testHosts() })) }
        val response = client.post("/mcp") {
            header(HttpHeaders.Authorization, "Bearer token")
            header(HttpHeaders.ContentType, "application/json")
            setBody(ByteArray(mcpBodyLimitBytes + 1))
        }
        assertEquals(413, response.status.value)
        assertEquals("Too large", response.bodyAsText())
    }

    @Test fun theUploadPageKeepsItsOwnOriginSoItsFormIsAdmitted() = testApplication {
        val inbox = Inbox(newInboxDir())
        application { receptorModule(HttpConfig(mcp, signedIn, recordInputFailure = {}, allowedHosts = { testHosts() }, files = inbox)) }
        try {
            val page = client.get("/u/token")
            assertEquals(200, page.status.value)
            assertEquals(listOf("same-origin"), page.headers.getAll("Referrer-Policy"))
            val form = formData { append("file", byteArrayOf(1, 2, 3), Headers.build { append(HttpHeaders.ContentDisposition, "filename=\"a.bin\"") }) }
            val posted = client.post("/u/token") { header(HttpHeaders.Origin, "http://localhost"); setBody(MultiPartFormDataContent(form)) }
            assertEquals(200, posted.status.value, posted.bodyAsText())
            val opaque = client.post("/u/token") { header(HttpHeaders.Origin, "null"); setBody(MultiPartFormDataContent(form)) }
            assertEquals(403, opaque.status.value)
            assertEquals(1, inbox.saved.size)
        } finally {
            inbox.dir.deleteRecursively()
        }
    }
}
