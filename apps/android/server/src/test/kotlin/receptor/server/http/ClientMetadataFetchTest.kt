package receptor.server.http

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ClientMetadataFetchTest {
    private val events = mutableListOf<String>()
    private val opened = mutableListOf<URL>()
    private var disconnects = 0
    private val document = """{"client_name":"Client","redirect_uris":["https://client.example/cb"]}"""

    private fun connection(body: () -> InputStream) = object : ClientMetadataFetch.MetadataConnection {
        override fun openBody() = body()
        override fun disconnect() { disconnects++ }
    }

    private fun fetcher(addresses: List<String>, totalTimeoutMs: Long = 10_000, body: () -> InputStream = { ByteArrayInputStream(document.toByteArray()) }) =
        ClientMetadataFetch(events::add, totalTimeoutMs, resolve = { addresses.map(InetAddress::getByName) }, open = { opened += it; connection(body) })

    @Test fun aPublicHostIsFetchedAndParsed() = runBlocking {
        val metadata = fetcher(listOf("93.184.215.14")).fetch("https://client.example/doc")
        assertEquals("Client", metadata!!["client_name"]!!.jsonPrimitive.content)
        assertEquals(listOf("https://client.example/doc"), opened.map { it.toString() })
        assertEquals(1, disconnects)
        assertEquals(emptyList(), events)
    }

    @Test fun privateLoopbackLinkLocalTailnetAndUniqueLocalHostsAreNeverOpened() = runBlocking {
        val refused = listOf(
            listOf("10.0.0.5"), listOf("127.0.0.1"), listOf("169.254.169.254"), listOf("100.100.100.100"),
            listOf("192.168.1.10"), listOf("fd7a:115c:a1e0::1"), listOf("::1"), listOf("2002:a00:1::"),
            listOf("93.184.215.14", "100.64.0.1"), emptyList(),
        )
        for (addresses in refused) {
            events.clear()
            assertNull(fetcher(addresses).fetch("https://client.example/doc"), addresses.toString())
            assertEquals(listOf("OAuth client metadata host not public"), events)
        }
        assertEquals(emptyList(), opened)
    }

    @Test fun aFailedLookupIsRecordedWithoutTheHost() = runBlocking {
        val failing = ClientMetadataFetch(events::add, resolve = { throw java.net.UnknownHostException(it) }, open = { opened += it; error("unused") })
        assertNull(failing.fetch("https://secret-host.example/doc"))
        assertEquals(listOf("OAuth client metadata lookup failed"), events)
        assertEquals(emptyList(), opened)
    }

    @Test fun aBodyOver64KbIsRefused() = runBlocking {
        val padded = "{\"client_name\":\"" + "a".repeat(64 * 1024) + "\"}"
        assertNull(fetcher(listOf("93.184.215.14")) { ByteArrayInputStream(padded.toByteArray()) }.fetch("https://client.example/doc"))
        assertEquals(listOf("OAuth client metadata fetch failed"), events)
    }

    @Test fun aServerThatStallsBeforeItsBodyIsCutOffAtTheDeadline() = runBlocking {
        val released = CountDownLatch(1)
        val stalled = ClientMetadataFetch(events::add, 200, resolve = { listOf(InetAddress.getByName("93.184.215.14")) }, open = {
            object : ClientMetadataFetch.MetadataConnection {
                override fun openBody(): InputStream {
                    if (!released.await(30, TimeUnit.SECONDS)) error("never released")
                    throw IOException("closed")
                }
                override fun disconnect() = released.countDown()
            }
        })
        val startedMs = System.nanoTime() / 1_000_000
        assertNull(stalled.fetch("https://client.example/doc"))
        assertTrue(System.nanoTime() / 1_000_000 - startedMs < 5_000)
        assertEquals(listOf("OAuth client metadata fetch failed"), events)
    }
}
