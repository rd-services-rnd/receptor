package receptor.server.hosted

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.jsonObject
import receptor.core.ReceptorJson
import receptor.core.gateway.GatewayBinaryFrame
import receptor.core.gateway.GatewayBody
import receptor.core.gateway.GatewayInput
import receptor.core.gateway.GatewayReply
import receptor.core.gateway.ReplyCredit
import receptor.server.files.Download
import receptor.server.http.HttpReply
import java.io.EOFException
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GatewayExchangeTest {
    private val home: File = Files.createTempDirectory("receptor-gateway-exchange").toFile()
    private val id = "0123456789abcdef0123456789abcdef"
    private val sent = mutableListOf<GatewayFrame>()
    private val credit = ReplyCredit()
    private val exchange = GatewayExchange(GatewayInput.Request(id, "GET", "/f/token/file.bin", emptyMap(), emptyMap(), GatewayBody.Text("")), credit, {}) { sent += it }

    @AfterTest fun clean() { home.deleteRecursively() }

    private class ShrunkFile(path: String, private val claimedBytes: Long) : File(path) {
        override fun length(): Long = claimedBytes
    }

    private fun fileOf(size: Int): File = File(home, "file.bin").apply { writeBytes(ByteArray(size) { (it * 31).toByte() }) }

    private fun texts(): List<Map<String, String>> =
        sent.filterIsInstance<GatewayFrame.Text>().map { frame -> ReceptorJson.parseToJsonElement(frame.text).jsonObject.mapValues { it.value.toString() } }

    private fun replyBytes(): ByteArray = sent.filterIsInstance<GatewayFrame.Binary>()
        .map { checkNotNull(GatewayBinaryFrame.parse(it.bytes)).payload }.fold(ByteArray(0)) { all, next -> all + next }

    @Test fun `a download whose file is shorter than its length fails instead of ending cleanly`() = runBlocking {
        val actual = fileOf(500_000)
        assertFailsWith<EOFException> { exchange.respondDownload(Download.WholeFile(ShrunkFile(actual.path, 700_000))) }
        assertEquals(listOf("head"), texts().map { it.getValue("t").trim('"') })
        assertEquals(500_000, replyBytes().size)
    }

    @Test fun `a reply that fails after its bytes started ends with the failure, never with a whole end`() = runBlocking {
        assertFailsWith<EOFException> { exchange.respondDownload(Download.WholeFile(ShrunkFile(fileOf(300_000).path, 400_000))) }
        exchange.respondFailed()
        val frames = texts()
        assertEquals(listOf("head", "end"), frames.map { it.getValue("t").trim('"') })
        assertEquals("true", frames.last()["failed"])
        assertTrue(sent.filterIsInstance<GatewayFrame.Binary>().isNotEmpty(), "the failure came after some chunks")
        assertContentEquals(fileOf(300_000).readBytes(), replyBytes())
    }

    @Test fun `a reply that fails before anything was sent is a whole 500 reply, not a failed end`() = runBlocking {
        exchange.respondFailed()
        val frames = texts()
        assertEquals(listOf("head", "chunk", "end"), frames.map { it.getValue("t").trim('"') })
        assertEquals("500", frames.first()["status"])
        assertEquals(null, frames.last()["failed"])
    }

    @Test fun `a download that completes ends whole`() = runBlocking {
        exchange.respondDownload(Download.WholeFile(fileOf(300_000)))
        val frames = texts()
        assertEquals(listOf("head", "end"), frames.map { it.getValue("t").trim('"') })
        assertEquals(null, frames.last()["failed"])
        assertContentEquals(fileOf(300_000).readBytes(), replyBytes())
    }

    private val window = GatewayReply.REPLY_WINDOW_BYTES
    private val chunk = GatewayReply.MAX_BINARY_CHUNK_BYTES.toLong()

    private fun binaryFrames(): Int = sent.count { it is GatewayFrame.Binary }

    private suspend fun waitForBinaryFrames(count: Int) = withTimeout(10_000) { while (binaryFrames() < count) delay(5) }

    private suspend fun assertStillAt(binaryFrames: Int) {
        delay(300)
        assertEquals(binaryFrames, binaryFrames(), "the sender went on without credit")
        assertTrue(texts().none { it.getValue("t").trim('"') == "end" }, "the reply ended without its bytes")
    }

    private fun CoroutineScope.respondInBackground(download: Download): Job = launch { exchange.respondDownload(download) }

    @Test fun `a download stops after one window of bytes and goes on, a frame at a time, as credit comes`() = runBlocking {
        val content = fileOf(3 * 1024 * 1024)
        val reply = respondInBackground(Download.WholeFile(content))
        waitForBinaryFrames((window / chunk).toInt())
        assertStillAt((window / chunk).toInt())
        assertEquals(window, replyBytes().size.toLong())
        credit.grant(chunk)
        waitForBinaryFrames((window / chunk).toInt() + 1)
        assertStillAt((window / chunk).toInt() + 1)
        credit.grant(window)
        credit.grant(window)
        withTimeout(10_000) { reply.join() }
        assertContentEquals(content.readBytes(), replyBytes())
        assertEquals(listOf("head", "end"), texts().map { it.getValue("t").trim('"') })
    }

    @Test fun `a text reply is held to the window by its bytes, and finishes when credit comes`() = runBlocking {
        val body = "é".repeat(GatewayReply.MAX_CHUNK_CHARS * 3)
        val reply = launch { exchange.respond(HttpReply.Text(200, "text/plain", body)) }
        withTimeout(10_000) { while (texts().count { it.getValue("t").trim('"') == "chunk" } < 2) delay(5) }
        delay(300)
        assertEquals(listOf("head", "chunk", "chunk"), texts().map { it.getValue("t").trim('"') })
        assertFalse(reply.isCompleted)
        credit.grant(window)
        withTimeout(10_000) { reply.join() }
        assertEquals(listOf("head", "chunk", "chunk", "chunk", "end"), texts().map { it.getValue("t").trim('"') })
    }

    @Test fun `a small reply never waits for credit`() = runBlocking {
        exchange.respond(HttpReply.Text(200, "text/plain", "x".repeat(200_000)))
        assertEquals(listOf("head", "chunk", "end"), texts().map { it.getValue("t").trim('"') })
    }

    @Test fun `a download that waits for credit that never comes ends when it is cancelled, and sends no end`() = runBlocking {
        val reply = respondInBackground(Download.WholeFile(fileOf(3 * 1024 * 1024)))
        waitForBinaryFrames((window / chunk).toInt())
        assertStillAt((window / chunk).toInt())
        reply.cancel()
        withTimeout(10_000) { reply.join() }
        assertTrue(reply.isCancelled)
        delay(100)
        assertTrue(texts().none { it.getValue("t").trim('"') == "end" })
    }

    @Test fun `a zipped folder that waits for credit that never comes ends when it is cancelled`() = runBlocking {
        val folder = File(home, "folder").apply { mkdirs() }
        File(folder, "a.bin").writeBytes(ByteArray(3 * 1024 * 1024).also { java.util.Random(7).nextBytes(it) })
        val reply = respondInBackground(Download.ZippedFolder(folder))
        waitForBinaryFrames((window / chunk).toInt())
        assertStillAt((window / chunk).toInt())
        reply.cancel()
        withTimeout(10_000) { reply.join() }
        assertTrue(reply.isCancelled)
    }
}
