package receptor.server.http

import receptor.core.connection.ListenPort
import receptor.core.connection.PublicOrigin
import java.net.BindException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class LocalPortsTest : EndToEndFixture() {
    private val origin = requireNotNull(PublicOrigin.findDirect("https://phone.example") {})
    private val port = findFreePort()
    private val publicPort = findFreePort()
    private val ports = LocalPorts(inputFailures::add, port, publicPort)
    private val config = HttpConfig(mcp, auth, inputFailures::add, { testHosts() })

    @AfterTest fun closePorts() = ports.close()

    @Test fun `pausing keeps both ports and answers that Receptor is paused`() {
        ports.answerWith(config)
        ports.bind(null)
        ports.bindPublic(origin)
        assertEquals(200, send(publicPort))
        assertEquals(421, send(port))
        ports.answerWith(null)
        for (held in listOf(port, publicPort)) {
            assertEquals(503, send(held))
            assertEquals(503, send(held, "POST /token", "refresh_token=secret"))
            assertFailsWith<BindException> { bindAsAnotherApp(held).close() }
        }
        ports.answerWith(config)
        assertEquals(200, send(publicPort))
        assertEquals(emptyList(), inputFailures)
    }

    @Test fun `closing gives both ports back`() {
        ports.bind(null)
        ports.bindPublic(origin)
        ports.close()
        for (freed in listOf(port, publicPort)) bindAsAnotherApp(freed).close()
    }

    @Test fun `a web address whose port was taken is served once the port is free`() {
        ports.answerWith(config)
        ports.bind(null)
        bindAsAnotherApp(publicPort).use { ports.bindPublic(origin) }
        assertEquals(listOf(LocalPorts.PUBLIC_PORT_TAKEN), inputFailures)
        assertEquals(setOf(ListenPort.WEB_ADDRESS), ports.listTaken())
        ports.bindPublic(origin)
        assertEquals(200, send(publicPort))
        assertEquals(emptySet(), ports.listTaken())
    }

    @Test fun `a taken port is logged once however often it is tried, and taken back once it is free`() {
        ports.answerWith(config)
        bindAsAnotherApp(port).use {
            repeat(3) { ports.bind(null) }
            assertEquals(setOf(ListenPort.THIS_PHONE), ports.listTaken())
            assertEquals(emptyList(), ports.listHeldAddresses())
        }
        ports.bind(null)
        assertEquals(emptySet(), ports.listTaken())
        assertEquals(421, send(port))
        assertEquals(listOf(LocalPorts.PRIVATE_PORT_TAKEN), inputFailures)
    }

    @Test fun `only the address another app took is given up`() {
        bindAsAnotherApp(port).use { ports.bind("127.0.0.2") }
        assertEquals(setOf(ListenPort.THIS_PHONE), ports.listTaken())
        assertEquals(listOf("127.0.0.2"), ports.listHeldAddresses())
    }

    @Test fun `a taken port stops counting once Receptor no longer needs it`() {
        ports.bind(null)
        bindAsAnotherApp(publicPort).use { ports.bindPublic(origin) }
        ports.bindPublic(null)
        assertEquals(emptySet(), ports.listTaken())
    }

    @Test fun `a port another app holds is left to it without an uncaught failure`() {
        val uncaught = CopyOnWriteArrayList<Throwable>()
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, e -> uncaught += e }
        try {
            bindAsAnotherApp(port).use { runCatching { ports.bind(null) } }
            Thread.sleep(300)
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(before)
        }
        assertEquals(emptyList(), uncaught.toList())
    }

    private fun send(to: Int, target: String = "GET /.well-known/openid-configuration", body: String = "") =
        Socket(LocalHttpServer.LOOPBACK, to).use {
            it.soTimeout = 5_000
            it.getOutputStream().write("$target HTTP/1.1\r\nHost: ${origin.host}\r\nConnection: close\r\nContent-Length: ${body.length}\r\n\r\n$body".toByteArray())
            it.getInputStream().readBytes().decodeToString().substringAfter("HTTP/1.1 ").substringBefore(' ').toInt()
        }

    private fun bindAsAnotherApp(port: Int) = ServerSocket(port, 1, InetAddress.getByName(LocalHttpServer.LOOPBACK))

    private fun findFreePort() = ServerSocket(0).use { it.localPort }
}
