package receptor.server.hosted

import receptor.core.files.FrontHome
import receptor.shell.FrontHomes
import receptor.core.gateway.GatewayReply
import receptor.core.http.BodyLimit
import receptor.server.files.ConfinedFileLinks
import receptor.server.files.FileLinks
import receptor.server.files.SharedFile
import receptor.server.files.UploadTarget
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipInputStream
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GatewayFileLinkTest {
    private val files = Files.createTempDirectory("receptor-gateway-files").toFile()
    private val frontHomes = FrontHomes(files)
    private val frontHome = FrontHome.parse("gateway")
    private val home = frontHomes.getFolders(frontHome).home.apply { mkdirs() }
    private val inbox = File(home, "inbox")
    private val claims = mutableListOf<String>()
    private val uploads = mutableListOf<Triple<String, String, Long>>()
    private val usedUploads = mutableSetOf<String>()
    private val shares = mutableMapOf<String, String>()
    private val onceShares = mutableSetOf<String>()
    private val usedOnceShares = mutableSetOf<String>()
    private val claimedShares = mutableListOf<String>()
    private var uploadDir = inbox.path

    private val links = object : FileLinks {
        override suspend fun peekShare(token: String): SharedFile? = if (token in usedOnceShares) null else shares[token]?.let { SharedFile(it, frontHome = frontHome) }
        override suspend fun claimShare(token: String): SharedFile? {
            claimedShares += token
            val shared = peekShare(token)
            if (shared != null && token in onceShares) usedOnceShares += token
            return shared
        }
        override suspend fun peekUpload(token: String) = if (token.startsWith("up") && token !in usedUploads) UploadTarget(uploadDir, 3_000_000, frontHome = frontHome) else null
        override suspend fun claimUpload(token: String): UploadTarget? { claims += token; return peekUpload(token)?.also { usedUploads += token } }
        override suspend fun uploaded(token: String, path: String, bytes: Long) { uploads += Triple(token, path, bytes) }
    }

    private val relay = GatewayRelayHarness(home, ConfinedFileLinks(links, frontHomes))

    @AfterTest fun clean() { files.deleteRecursively() }

    private val everyByte = ByteArray(256) { it.toByte() }
    private fun bytesOf(size: Int) = ByteArray(size) { (it * 31 + it / 256).toByte() }

    private fun file(name: String, content: ByteArray): String = File(home, name).apply { writeBytes(content) }.path

    @Test fun `a shared file streams as binary chunks that add up to its bytes, with its name and length`() = relay.run {
        val content = bytesOf(500_000)
        shares["share1"] = file("photo.jpg", content)
        val reply = get("/f/share1/photo.jpg")
        assertEquals(200, reply.status)
        assertContentEquals(content, reply.bytes)
        assertTrue(reply.chunkCount > 1, "a half-megabyte file comes in more than one chunk")
        assertEquals("image/jpeg", reply.headers.header("content-type"))
        assertEquals("attachment; filename=photo.jpg", reply.headers.header("content-disposition"))
        assertEquals("500000", reply.headers.header("content-length"))
    }

    @Test fun `a download of several windows comes through whole when the relay grants credit as it reads`() = relay.run {
        val content = bytesOf(3 * 1024 * 1024 + 12_345)
        shares["share1"] = file("big.bin", content)
        val reply = get("/f/share1/big.bin")
        assertEquals(200, reply.status)
        assertContentEquals(content, reply.bytes)
    }

    @Test fun `stalled downloads fill only the file link places and leave the rest of the phone answering`() = relay.run {
        shares["share1"] = file("big.bin", bytesOf(3 * 1024 * 1024))
        val stalled = List(GatewayLink.MAX_RUNNING_FILE_LINKS) {
            startRequest("GET", "/f/share1/big.bin").also { assertEquals("200", readHead().header("status")); drainBinary() }
        }
        assertEquals(503, get("/f/share1/big.bin").status)
        assertEquals(404, get("/unknown").status)
        cancel(stalled.first())
        startRequest("GET", "/f/share1/big.bin")
        assertEquals("200", readHead().header("status"))
    }

    @Test fun `a download the relay gives no credit stops after one window, goes on as credit comes and finishes whole`() = relay.run {
        val window = GatewayReply.REPLY_WINDOW_BYTES
        val frame = GatewayReply.MAX_BINARY_CHUNK_BYTES.toLong()
        val content = bytesOf(3 * 1024 * 1024)
        shares["share1"] = file("big.bin", content)
        val id = startRequest("GET", "/f/share1/big.bin")
        val head = readHead()
        val first = drainBinary()
        assertEquals(window, first.size.toLong())
        sendCredit(id, frame)
        val second = drainBinary()
        assertEquals(frame, second.size.toLong())
        sendCredit(id, window)
        val rest = readBody(head)
        assertEquals(false, rest.isFailed)
        assertContentEquals(content, first + second + rest.bytes)
    }

    @Test fun `a download waiting for credit stops when the relay cancels it, and credit that comes after is ignored`() = relay.run {
        shares["share1"] = file("big.bin", bytesOf(3 * 1024 * 1024))
        val id = startRequest("GET", "/f/share1/big.bin")
        readHead()
        assertEquals(GatewayReply.REPLY_WINDOW_BYTES, drainBinary().size.toLong())
        cancel(id)
        sendCredit(id, GatewayReply.REPLY_WINDOW_BYTES)
        assertTrue(hearsNothing())
    }

    @Test fun `credit for a request nobody is answering is ignored`() = relay.run {
        sendCredit(newRequestId(), 4096)
        assertTrue(hearsNothing())
        shares["share1"] = file("a.txt", bytesOf(10))
        assertEquals(200, get("/f/share1/a.txt").status)
    }

    @Test fun `every byte value comes through a download unchanged`() = relay.run {
        shares["share1"] = file("all.bin", everyByte)
        assertContentEquals(everyByte, get("/f/share1/all.bin").bytes)
    }

    @Test fun `an empty file is a head and an end`() = relay.run {
        shares["share1"] = file("empty.txt", ByteArray(0))
        val reply = get("/f/share1/empty.txt")
        assertEquals(200, reply.status)
        assertEquals(0, reply.chunkCount)
        assertEquals("0", reply.headers.header("content-length"))
    }

    @Test fun `a shared folder streams as a zip with no length`() = relay.run {
        val folder = File(home, "folder").apply { mkdirs() }
        File(folder, "a.bin").writeBytes(bytesOf(300_000))
        File(folder, "sub").mkdirs()
        File(folder, "sub/b.txt").writeText("bee")
        val other = frontHomes.getFolders(FrontHome.parse("other")).home.apply { mkdirs() }
        val privateFile = File(other, "private.txt").apply { writeText("private") }
        Files.createSymbolicLink(File(folder, "alias.txt").toPath(), privateFile.toPath())
        Files.createSymbolicLink(File(folder, "alias").toPath(), other.toPath())
        shares["share2"] = folder.path
        val reply = get("/f/share2")
        assertEquals(200, reply.status)
        assertEquals("application/zip", reply.headers.header("content-type"))
        assertEquals("attachment; filename=folder.zip", reply.headers.header("content-disposition"))
        assertNull(reply.headers.header("content-length"))
        val zip = ZipInputStream(ByteArrayInputStream(reply.bytes))
        val entries = generateSequence { zip.nextEntry }.associate { it.name to zip.readBytes() }
        assertEquals(setOf("folder/a.bin", "folder/sub/b.txt"), entries.keys)
        assertContentEquals(bytesOf(300_000), entries.getValue("folder/a.bin"))
        assertEquals("bee", entries.getValue("folder/sub/b.txt").toString(Charsets.UTF_8))
    }

    @Test fun `a shared file that can't be read once the download has begun ends with the failure, not as an empty whole file`() = relay.run {
        val path = file("locked.bin", bytesOf(1_000))
        shares["share3"] = path
        if (!File(path).setReadable(false)) return@run
        if (File(path).canRead()) return@run
        val reply = get("/f/share3/locked.bin")
        assertEquals(200, reply.status)
        assertTrue(reply.isFailed, "the reply ended whole")
        assertEquals(0, reply.chunkCount)
    }

    @Test fun `a share link that is not live, or whose file is gone, says so`() = relay.run {
        val missing = get("/f/nope/x.txt")
        assertEquals(404, missing.status)
        assertEquals("This link has expired or never existed.\n", missing.text)
        shares["gone"] = File(home, "deleted.txt").path
        val gone = get("/f/gone/deleted.txt")
        assertEquals(410, gone.status)
        assertEquals("The shared file is no longer there.\n", gone.text)
    }

    @Test fun `a browser that opens a gone link through the gateway gets the page that says to ask for a new one`() = relay.run {
        shares["gone"] = File(home, "deleted.txt").path
        val browser = mapOf("accept" to "text/html")
        listOf(get("/f/nope/x.txt", browser) to 404, get("/f/gone/deleted.txt", browser) to 410, get("/u/other", browser) to 404).forEach { (reply, status) ->
            assertEquals(status, reply.status)
            assertEquals("text/html; charset=UTF-8", reply.headers.header("content-type"))
            assertTrue(reply.text.contains("<h1>Can&#39;t open this link</h1><p>Ask the person who sent it for a new one.</p>"), reply.text)
        }
    }

    @Test fun `a shared file or folder deleted after the link was made is answered 410 with no download head`() = relay.run {
        val path = file("report.bin", bytesOf(1_000))
        val folder = File(home, "photos").apply { mkdirs() }
        File(folder, "a.jpg").writeBytes(bytesOf(10))
        shares["file1"] = path
        shares["folder1"] = folder.path
        assertEquals(200, get("/f/file1/report.bin").status)
        assertEquals(200, get("/f/folder1").status)

        File(path).delete()
        folder.deleteRecursively()

        listOf("/f/file1/report.bin", "/f/folder1").forEach { requestPath ->
            val reply = get(requestPath)
            assertEquals(410, reply.status, requestPath)
            assertEquals("The shared file is no longer there.\n", reply.text, requestPath)
            assertNull(reply.headers.header("content-disposition"), requestPath)
            assertEquals(false, reply.isFailed, requestPath)
        }
    }

    @Test fun `a once-only link to a deleted file is not used up by the failed download`() = relay.run {
        shares["once1"] = File(home, "once.bin").path
        onceShares += "once1"
        assertEquals(410, get("/f/once1/once.bin").status)
        assertEquals(emptyList(), claimedShares)

        file("once.bin", bytesOf(100))
        assertEquals(200, get("/f/once1/once.bin").status)
        assertEquals(listOf("once1"), claimedShares)
        assertEquals(404, get("/f/once1/once.bin").status, "used up by the download that was served")
    }

    @Test fun `a path that is not a file link is not found`() = relay.run {
        assertEquals(404, get("/f/").status)
        assertEquals(404, get("/f/bad.token/x").status)
        assertEquals(404, get("/u/up1/extra").status)
    }

    @Test fun `the upload page keeps its form policy and same-origin referrer policy, and states the gateway's size limit`() = relay.run {
        val page = get("/u/up1")
        assertEquals(200, page.status)
        assertEquals("same-origin", page.headers.header("referrer-policy"))
        assertEquals(setOf("default-src 'none'", "style-src 'unsafe-inline'", "form-action 'self'"), page.headers.header("content-security-policy")!!.split("; ").toSet())
        assertEquals("DENY", page.headers.header("x-frame-options"))
        assertTrue(page.text.contains("The link works once. Uploads through the Receptor address can be up to 4 MB."), page.text)
        val gone = get("/u/other")
        assertEquals(404, gone.status)
        assertEquals("no-referrer", gone.headers.header("referrer-policy"))
    }

    private fun multipart(vararg names: String, content: ByteArray = everyByte): Pair<String, ByteArray> {
        val boundary = "gateway-boundary"
        val body = java.io.ByteArrayOutputStream()
        for (name in names) {
            body.write("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"$name\"\r\nContent-Type: application/octet-stream\r\n\r\n".toByteArray())
            body.write(content)
            body.write("\r\n".toByteArray())
        }
        body.write("--$boundary--\r\n".toByteArray())
        return "multipart/form-data; boundary=$boundary" to body.toByteArray()
    }

    @Test fun `a form upload is saved whole, claims the link once and is answered as the page asks`() = relay.run {
        val (type, body) = multipart("cut.apk")
        val reply = send("POST", "/u/up1", mapOf("content-type" to type, "content-length" to body.size.toString(), "accept" to "text/html"), body)
        assertEquals(200, reply.status)
        assertTrue(reply.text.contains("The phone has the file."), reply.text)
        assertContentEquals(everyByte, File(inbox, "cut.apk").readBytes())
        assertEquals(listOf("up1"), claims)
        assertEquals(listOf(256L), uploads.map { it.third })
        val again = send("POST", "/u/up1", mapOf("content-type" to type), body)
        assertEquals(404, again.status)
        assertEquals("This upload link has expired or has been used.\n", again.text)
    }

    @Test fun `a raw upload takes its name from the path, decoded, and keeps its bytes`() = relay.run {
        val content = bytesOf(120_000)
        val reply = send("PUT", "/u/up2/my%20photo.jpg", mapOf("content-type" to "application/octet-stream", "content-length" to "120000"), content)
        assertEquals(200, reply.status)
        assertEquals("ok my photo.jpg\n", reply.text)
        assertContentEquals(content, File(inbox, "my photo.jpg").readBytes())
    }

    @Test fun `a raw upload takes its name from the query when the path has none`() = relay.run {
        val reply = send("PUT", "/u/up3?name=..%2F..%2Fphoto.jpg", emptyMap(), byteArrayOf(0, 1, -1))
        assertEquals("ok photo.jpg\n", reply.text)
        assertContentEquals(byteArrayOf(0, 1, -1), File(inbox, "photo.jpg").readBytes())
    }

    @Test fun `an upload that is not as long as its content length says is not saved and leaves the link unused`() = relay.run {
        val reply = send("PUT", "/u/up4/cut.bin", mapOf("content-length" to "100"), bytesOf(40))
        assertEquals(500, reply.status)
        assertEquals(emptyList(), claims)
        assertEquals(emptyList(), uploads)
        assertEquals(emptyList(), inbox.listFiles()?.toList().orEmpty())
        assertEquals(200, get("/u/up4").status, "the link is still open")
    }

    @Test fun `an upload bigger than the gateway's body limit is refused and nothing is saved or claimed`() = relay.run {
        val reply = send("PUT", "/u/up5/big.bin", emptyMap(), ByteArray(BodyLimit.GATEWAY_UPLOAD.maxBytes.toInt() + 1))
        assertEquals(413, reply.status)
        assertEquals(emptyList(), claims)
        assertEquals(emptyList(), uploads)
    }

    @Test fun `an upload into a folder outside the phone's file roots is refused as an expired link`() = relay.run {
        uploadDir = Files.createTempDirectory("outside-roots").toFile().also { it.deleteOnExit() }.path
        val reply = send("PUT", "/u/up6/x.bin", emptyMap(), byteArrayOf(1))
        assertEquals(404, reply.status)
        assertEquals(emptyList(), claims)
        assertEquals(404, get("/u/up6").status)
    }

    @Test fun `an upload that names its body is answered only when the body frame arrives`() = relay.run {
        val id = newRequestId()
        announceBody(id, "PUT", "/u/up8/late.bin", 5)
        assertTrue(hearsNothing(), "the phone answered before it had the body")
        sendBodyFrame(id, byteArrayOf(1, 2, 3, 4, 5))
        val reply = readReply()
        assertEquals("ok late.bin\n", reply.text)
        assertContentEquals(byteArrayOf(1, 2, 3, 4, 5), File(inbox, "late.bin").readBytes())
    }

    @Test fun `a body frame as long as the request did not name drops the request, answers it 503 and saves nothing`() = relay.run {
        val id = newRequestId()
        announceBody(id, "PUT", "/u/up9/short.bin", 5)
        sendBodyFrame(id, byteArrayOf(1, 2, 3))
        assertEquals(503, readReply().status)
        sendBodyFrame(id, byteArrayOf(1, 2, 3, 4, 5))
        assertEquals(503, readReply().status)
        assertTrue(hearsNothing())
        assertEquals(emptyList(), claims)
        assertEquals(emptyList(), inbox.listFiles()?.toList().orEmpty())
    }

    @Test fun `a body frame for a request nobody announced is answered 503 and starts nothing`() = relay.run {
        sendBodyFrame(newRequestId(), byteArrayOf(1))
        val reply = readReply()
        assertEquals(503, reply.status)
        assertEquals("Receptor can't take this request right now. Try again.", reply.text)
        assertTrue(hearsNothing())
        assertEquals(emptyList(), claims)
    }

    @Test fun `a request cancelled while it waits for its body is dropped, and the body that follows starts nothing`() = relay.run {
        val id = newRequestId()
        announceBody(id, "PUT", "/u/up10/gone.bin", 2)
        cancel(id)
        sendBodyFrame(id, byteArrayOf(1, 2))
        assertEquals(503, readReply().status)
        assertEquals(emptyList(), claims)
        assertEquals(emptyList(), inbox.listFiles()?.toList().orEmpty())
    }

    @Test fun `with no file links on the phone a file path is not found`() = GatewayRelayHarness(home, files = null).run {
        assertEquals(404, get("/f/share1/x").status)
        assertEquals(404, get("/u/up1").status)
    }

    @Test fun `a form with two files of one name saves both under their own names`() = relay.run {
        val (type, body) = multipart("a.bin", "a.bin", content = byteArrayOf(5))
        val reply = send("POST", "/u/up7", mapOf("content-type" to type), body)
        assertEquals(200, reply.status)
        assertEquals("ok a.bin a-1.bin\n", reply.text)
        assertEquals(listOf(1L, 1L), uploads.map { it.third })
    }
}
