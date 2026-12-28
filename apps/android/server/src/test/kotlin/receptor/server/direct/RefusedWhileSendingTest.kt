package receptor.server.direct

import receptor.core.connection.PublicOrigin
import receptor.server.http.EndToEndFixture
import receptor.server.http.HttpConfig
import receptor.server.http.LocalHttpServer
import receptor.server.http.testHosts
import java.io.IOException
import java.net.Socket
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.fail

class RefusedWhileSendingTest : EndToEndFixture() {
    private val origin = requireNotNull(PublicOrigin.findDirect("https://phone.example") {})
    private val config = HttpConfig(mcp, auth, inputFailures::add, ::testHosts)

    @Test fun `an agent that is refused while it sends can finish sending and read the reply`() = withListener { port ->
        connect(port).use { agent ->
            agent.send("POST /mcp HTTP/1.1\r\nHost: ${origin.host}\r\nContent-Length: ${PART.length * PARTS}\r\n\r\n")
            repeat(PARTS) {
                Thread.sleep(PAUSE_MS)
                agent.send(PART)
            }
            assertEquals("HTTP/1.1 401 Unauthorized", agent.readReply().lineSequence().first())
        }
    }

    @Test fun `an agent whose chunked body is too large can finish sending and read the reply`() = withListener { port ->
        connect(port).use { agent ->
            agent.send("POST /register HTTP/1.1\r\nHost: ${origin.host}\r\nTransfer-Encoding: chunked\r\n\r\n")
            repeat(PARTS) {
                Thread.sleep(PAUSE_MS)
                agent.send("${PART.length.toString(16)}\r\n$PART\r\n")
            }
            agent.send("0\r\n\r\n")
            assertEquals("HTTP/1.1 413 Payload Too Large", agent.readReply().lineSequence().first())
        }
    }

    @Test fun `every chunked body that is too large gets a reply`() = withListener { port ->
        repeat(ATTEMPTS) {
            connect(port).use { agent ->
                agent.send("POST /register HTTP/1.1\r\nHost: ${origin.host}\r\nTransfer-Encoding: chunked\r\n\r\n")
                repeat(4) { agent.send("${PART.length.toString(16)}\r\n$PART\r\n") }
                agent.send("0\r\n\r\n")
                assertEquals("HTTP/1.1 413 Payload Too Large", agent.readReply().lineSequence().first(), "attempt $it")
            }
        }
        assertEquals(emptyList(), inputFailures)
    }

    @Test fun `a refused agent that never stops sending loses its place`() = withListener(maxStrangers = 1) { port ->
        connect(port).use { agent ->
            agent.send("POST /mcp HTTP/1.1\r\nHost: ${origin.host}\r\nContent-Length: $ENDLESS\r\n\r\n")
            val sender = Thread {
                try {
                    while (true) {
                        agent.send("x")
                        Thread.sleep(PAUSE_MS)
                    }
                } catch (_: IOException) {
                    Unit
                }
            }.apply { start() }
            waitForPlace(port)
            sender.join(TIMEOUT_MS.toLong())
            assertFalse(sender.isAlive)
        }
    }

    private fun withListener(maxStrangers: Int = PublicListener.MAX_STRANGERS, check: (port: Int) -> Unit) =
        PublicListener({ config }, origin, jobScope, inputFailures::add, maxStrangers = maxStrangers).use { check(it.bind(null, 0)) }

    private fun waitForPlace(port: Int) {
        val deadlineNs = System.nanoTime() + TIMEOUT_MS * 1_000_000L
        while (System.nanoTime() < deadlineNs) {
            val reply = try {
                connect(port).use { next ->
                    next.send("GET /.well-known/openid-configuration HTTP/1.1\r\nHost: ${origin.host}\r\n\r\n")
                    next.readReply()
                }
            } catch (_: IOException) {
                ""
            }
            if (reply.startsWith("HTTP/1.1 200")) return
            Thread.sleep(PAUSE_MS)
        }
        fail("the place was never given back")
    }

    private fun connect(port: Int) = Socket(LocalHttpServer.LOOPBACK, port).apply { soTimeout = TIMEOUT_MS }

    private fun Socket.send(text: String) = getOutputStream().write(text.toByteArray())

    private fun Socket.readReply() = getInputStream().readBytes().decodeToString()

    private companion object {
        val PART = "x".repeat(65_536)
        const val PARTS = 64
        const val ATTEMPTS = 100
        const val PAUSE_MS = 10L
        const val TIMEOUT_MS = 10_000
        const val ENDLESS = 1_000_000_000
    }
}
