package receptor.server.files

import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipInputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FilesTest {
    private val root: File = Files.createTempDirectory("receptor-files").toFile()
    private val uploads = mutableListOf<String>()
    private var uploadUsed = false
    private var onceUsed = false
    private val shareClaims = mutableListOf<String>()

    private val links = object : FileLinks {
        override suspend fun peekShare(token: String) = when (token) {
            "file" -> SharedFile(File(root, "a.txt").path)
            "dir" -> SharedFile(File(root, "folder").path)
            "once" -> if (onceUsed) null else SharedFile(File(root, "once.txt").path)
            "raced" -> SharedFile(File(root, "a.txt").path)
            else -> null
        }
        override suspend fun claimShare(token: String): SharedFile? {
            shareClaims += token
            if (token == "raced") return null
            val shared = peekShare(token)
            if (token == "once" && shared != null) onceUsed = true
            return shared
        }
        override suspend fun peekUpload(token: String) = if (token == "up" && !uploadUsed) UploadTarget(File(root, "inbox").path, 1000) else null
        override suspend fun claimUpload(token: String) = peekUpload(token)?.also { uploadUsed = true }
        override suspend fun uploaded(token: String, path: String, bytes: Long) { uploads += "$path $bytes" }
    }

    @Test fun shareAndUpload() = testApplication {
        File(root, "a.txt").writeText("hello")
        File(root, "folder/sub").mkdirs()
        File(root, "folder/sub/b.txt").writeText("bee")
        application { routing { fileRoutes { links } } }

        val f = client.get("/f/file/a.txt")
        assertEquals("hello", f.bodyAsText())
        assertTrue(f.headers["Content-Disposition"]!!.contains("a.txt"))
        assertEquals(404, client.get("/f/nope").status.value)

        val zip = ZipInputStream(ByteArrayInputStream(client.get("/f/dir").bodyAsBytes()))
        val entry = zip.nextEntry!!
        assertEquals("folder/sub/b.txt", entry.name)
        assertEquals("bee", zip.readBytes().toString(Charsets.UTF_8))

        assertEquals(200, client.get("/u/up").status.value)
        val r = client.put("/u/up?name=..%2F..%2Fphoto.jpg") { setBody("12345") }
        assertEquals(200, r.status.value, r.bodyAsText())
        assertEquals("12345", File(root, "inbox/photo.jpg").readText())
        assertEquals(1, uploads.size)
        assertEquals(404, client.put("/u/up/again.txt") { setBody("x") }.status.value, "one-time link")
    }

    @Test fun aSharedFileOrFolderDeletedAfterTheLinkWasMadeIsGoneBeforeAnyDownloadBegins() = testApplication {
        val file = File(root, "a.txt").apply { writeText("hello") }
        val folder = File(root, "folder").apply { File(this, "sub").mkdirs(); File(this, "sub/b.txt").writeText("bee") }
        application { routing { fileRoutes { links } } }
        assertEquals(200, client.get("/f/file/a.txt").status.value)
        assertEquals(200, client.get("/f/dir").status.value)

        file.delete()
        folder.deleteRecursively()

        listOf("/f/file/a.txt", "/f/dir").forEach { path ->
            val reply = client.get(path)
            assertEquals(410, reply.status.value, path)
            assertEquals("The shared file is no longer there.\n", reply.bodyAsText(), path)
            assertNull(reply.headers["Content-Disposition"], path)
        }
        assertEquals(listOf("file", "dir"), shareClaims, "a download that served nothing claimed nothing")
    }

    @Test fun aOnceOnlyLinkToADeletedFileIsNotUsedUpByTheFailedDownload() = testApplication {
        application { routing { fileRoutes { links } } }
        assertEquals(410, client.get("/f/once/once.txt").status.value)

        assertEquals(emptyList(), shareClaims)

        File(root, "once.txt").writeText("back")
        val served = client.get("/f/once/once.txt")
        assertEquals(200, served.status.value)
        assertEquals("back", served.bodyAsText())
        assertEquals(listOf("once"), shareClaims)
        assertEquals(404, client.get("/f/once/once.txt").status.value, "used up by the download that was served")
    }

    @Test fun aLinkTakenByAnotherDownloadBetweenTheCheckAndTheClaimIsGoneAndServesNothing() = testApplication {
        File(root, "a.txt").writeText("hello")
        application { routing { fileRoutes { links } } }
        val reply = client.get("/f/raced/a.txt")
        assertEquals(404, reply.status.value)
        assertEquals("This link has expired or never existed.\n", reply.bodyAsText())
        assertNull(reply.headers["Content-Disposition"])
        assertEquals(listOf("raced"), shareClaims)
    }

    @Test fun aBrowserThatOpensAGoneOrMissingLinkGetsOnePageSayingToAskForANewLinkWithTheSameStatus() = testApplication {
        application { routing { fileRoutes { links } } }
        val replies = listOf(
            404 to client.get("/f/nope/x.txt") { header(HttpHeaders.Accept, "text/html") },
            410 to client.get("/f/once/once.txt") { header(HttpHeaders.Accept, "text/html") },
            404 to client.get("/u/gone") { header(HttpHeaders.Accept, "text/html") },
            404 to client.post("/u/gone") { header(HttpHeaders.Accept, "text/html") },
        )
        replies.forEach { (status, reply) ->
            assertEquals(status, reply.status.value)
            assertEquals("text/html; charset=UTF-8", reply.headers[HttpHeaders.ContentType])
            val page = reply.bodyAsText()
            assertTrue(page.contains("<h1>Can&#39;t open this link</h1><p>Ask the person who sent it for a new one.</p>"), page)
        }
    }

    @Test fun aClientThatIsNotABrowserKeepsThePlainWordsForAGoneOrMissingLink() = testApplication {
        application { routing { fileRoutes { links } } }
        assertEquals("This link has expired or never existed.\n", client.get("/f/nope/x.txt").bodyAsText())
        assertEquals("The shared file is no longer there.\n", client.get("/f/once/once.txt").bodyAsText())
        assertEquals("This upload link has expired or has been used.\n", client.put("/u/gone/a.txt") { setBody("x") }.bodyAsText())
    }

    @Test fun theUploadPageAllowsOnlyItsOwnFormAndSendsItsOriginOnReferrals() = testApplication {
        application { routing { fileRoutes { links } } }
        val page = client.get("/u/up")
        assertEquals(setOf("default-src 'none'", "style-src 'unsafe-inline'", "form-action 'self'"), page.headers.getAll("Content-Security-Policy")!!.single().split("; ").toSet())
        assertEquals("same-origin", page.headers["Referrer-Policy"])
        assertEquals("DENY", page.headers["X-Frame-Options"])
        assertEquals("no-referrer", client.get("/u/gone").headers["Referrer-Policy"])
    }
}
