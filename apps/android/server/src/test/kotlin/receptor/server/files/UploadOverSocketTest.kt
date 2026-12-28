package receptor.server.files

import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.routing.routing
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.IOException
import java.net.Socket
import java.nio.file.Files
import java.util.Collections
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class UploadOverSocketTest {
    private val root: File = Files.createTempDirectory("upload-over-socket").toFile()
    private val target = UploadTarget(root.path, 500L * 1024 * 1024)
    private val claims: MutableList<String> = Collections.synchronizedList(mutableListOf())
    private val saved: MutableList<Pair<String, Long>> = Collections.synchronizedList(mutableListOf())
    private var answerClaim: (String) -> UploadTarget? = { target }
    private val links = object : FileLinks {
        override suspend fun peekShare(token: String): SharedFile? = null
        override suspend fun claimShare(token: String): SharedFile? = null
        override suspend fun peekUpload(token: String) = target
        override suspend fun claimUpload(token: String): UploadTarget? { claims += token; return answerClaim(token) }
        override suspend fun uploaded(token: String, path: String, bytes: Long) { saved += path to bytes }
    }
    private val server: EmbeddedServer<*, *> = embeddedServer(CIO, port = 0, host = "127.0.0.1") { routing { fileRoutes { links } } }.start(wait = false)
    private val port = runBlocking { server.engine.resolvedConnectors().first().port }

    @AfterTest fun stop() {
        server.stop(0, 0)
        root.deleteRecursively()
    }

    private fun sendThenHangUp(head: String, body: ByteArray, startTogether: CyclicBarrier? = null): String = Socket("127.0.0.1", port).use { socket ->
        socket.soTimeout = 10_000
        startTogether?.await()
        socket.getOutputStream().apply { write(head.toByteArray()); write(body); flush() }
        socket.shutdownOutput()
        socket.getInputStream().readBytes().toString(Charsets.ISO_8859_1)
    }

    private fun rawHead(path: String, declaredBytes: Int) =
        "PUT $path HTTP/1.1\r\nHost: phone\r\nContent-Type: application/octet-stream\r\nContent-Length: $declaredBytes\r\nConnection: close\r\n\r\n"

    private fun multipartBody(fileBytes: ByteArray): ByteArray =
        "--b\r\nContent-Disposition: form-data; name=\"file\"; filename=\"cut.apk\"\r\nContent-Type: application/octet-stream\r\n\r\n".toByteArray() +
            fileBytes + "\r\n--b--\r\n".toByteArray()

    private fun multipartHead(declaredBytes: Int) =
        "POST /u/token HTTP/1.1\r\nHost: phone\r\nContent-Type: multipart/form-data; boundary=b\r\nContent-Length: $declaredBytes\r\nConnection: close\r\n\r\n"

    private fun awaitServerSettled() = Thread.sleep(500)

    private fun filesOnPhone() = root.walkTopDown().filter { it.isFile }.map { it.name }.toList()

    @Test fun aRawUploadCutShortIsNotSavedAndLeavesTheLinkUnused() {
        sendThenHangUp(rawHead("/u/token/cut.apk", 100_000), ByteArray(40_000) { 7 })
        awaitServerSettled()
        assertEquals(emptyList(), saved)
        assertEquals(emptyList(), claims)
        assertEquals(emptyList(), filesOnPhone())
    }

    @Test fun aMultipartUploadCutShortIsNotSavedAndLeavesTheLinkUnused() {
        val whole = multipartBody(ByteArray(100_000) { 7 })
        sendThenHangUp(multipartHead(whole.size), whole.copyOf(40_000))
        awaitServerSettled()
        assertEquals(emptyList(), saved)
        assertEquals(emptyList(), claims)
        assertEquals(emptyList(), filesOnPhone())
    }

    @Test fun aWholeRawUploadOverARealSocketIsSaved() {
        val reply = sendThenHangUp(rawHead("/u/token/whole.apk", 100_000), ByteArray(100_000) { 7 })
        assertTrue(reply.startsWith("HTTP/1.1 200"), reply.lineSequence().first())
        assertEquals(listOf(100_000L), saved.map { it.second })
        assertEquals(listOf("token"), claims)
    }

    @Test fun aWholeMultipartUploadOverARealSocketIsSaved() {
        val whole = multipartBody(ByteArray(100_000) { 7 })
        val reply = sendThenHangUp(multipartHead(whole.size), whole)
        assertTrue(reply.startsWith("HTTP/1.1 200"), reply.lineSequence().first())
        assertEquals(listOf(100_000L), saved.map { it.second })
        assertEquals(listOf("token"), claims)
    }

    @Test fun aClaimThatFailsAfterTheSaveLeavesNothingOnThePhone() {
        answerClaim = { throw IOException("synthetic broker failure") }
        val reply = sendThenHangUp(rawHead("/u/token/a.apk", 1_000), ByteArray(1_000) { 7 })
        assertTrue(reply.startsWith("HTTP/1.1 500"), reply.lineSequence().first())
        assertEquals(emptyList(), saved)
        assertEquals(emptyList(), filesOnPhone())
    }

    @Test fun twoUploadsOfOneNameOnOneLinkAtOnceKeepTheFileThatWasReported() {
        val used = AtomicBoolean(false)
        answerClaim = { if (used.compareAndSet(false, true)) target else null }
        repeat(30) { round ->
            used.set(false)
            saved.clear()
            root.listFiles()!!.forEach { it.delete() }
            val startTogether = CyclicBarrier(2)
            val replies: MutableList<String> = Collections.synchronizedList(mutableListOf())
            val senders = (1..2).map {
                thread { replies += sendThenHangUp(rawHead("/u/token/a.apk", 2_000), ByteArray(2_000) { 7 }, startTogether).lineSequence().first() }
            }
            senders.forEach { it.join() }
            assertEquals(1, replies.count { it.startsWith("HTTP/1.1 200") }, "round $round: $replies")
            val (path, bytes) = saved.single()
            assertEquals(2_000L, File(path).length(), "round $round: the reported file is missing or short")
            assertEquals(2_000L, bytes)
            assertEquals(listOf(File(path).name), filesOnPhone(), "round $round")
        }
    }
}
