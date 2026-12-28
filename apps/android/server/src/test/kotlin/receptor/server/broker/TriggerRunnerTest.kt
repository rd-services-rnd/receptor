package receptor.server.broker

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.mcp.Principal
import receptor.core.events.WebhookDelivery
import receptor.core.net.SitePattern
import receptor.core.net.SitePatternResult
import receptor.core.sandbox.SandboxRun
import receptor.core.sandbox.SandboxRunFrame
import receptor.core.sandbox.SandboxSlot
import receptor.core.wire.BrokerMethod
import receptor.core.wire.CallGrantReply
import receptor.core.wire.TriggerRun
import receptor.server.egress.EgressPolicyClient
import receptor.server.egress.EgressTracker
import receptor.server.mcp.CallGrantIssuer
import receptor.server.mcp.SandboxStream
import receptor.server.mcp.Sandboxes
import com.sun.net.httpserver.HttpServer
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TriggerRunnerTest {
    @Test fun failedWritesAndReadsDisconnectTheWebhook() {
        val delivery = WebhookDelivery("id", 1, "{}", "signature")
        for (failWrite in listOf(true, false)) {
            val connection = object : HttpURLConnection(URI("https://example.test").toURL()) {
                var disconnected = false
                override fun connect() = Unit
                override fun usingProxy() = false
                override fun disconnect() {
                    disconnected = true
                }

                override fun getOutputStream() = object : OutputStream() {
                    override fun write(value: Int) {
                        if (failWrite) throw IOException("write")
                    }
                }

                override fun getResponseCode(): Int = throw IOException("read")
            }
            assertFailsWith<IOException> { TriggerRunner.postWebhook(connection, delivery) }
            assertTrue(connection.disconnected)
        }
    }

    @Test fun aScriptsNetworkUseCarriesItsCommandUntilItEnds() = runBlocking {
        val tracker = EgressTracker(EgressPolicyClient.Closed, { error(it) })
        val script = TriggerRun.Script("run1", "t1", "Parcels", "curl example.com", 60, "grant", SandboxSlot.OFFLINE1, JsonObject(emptyMap()))
        val duringRun = CompletableDeferred<EgressTracker.ActiveCall?>()
        val grantEnded = CompletableDeferred<Unit>()
        val sandboxes = object : Sandboxes by Sandboxes.None {
            override suspend fun startRun(slot: SandboxSlot, run: SandboxRun): SandboxStream {
                duringRun.complete(tracker.currentCall(slot))
                val started = SandboxRunFrame.JobStarted("jabcdef", "/data/home/.receptor/jobs/jabcdef/log")
                val frames = listOf(started, SandboxRunFrame.JobEnded).joinToString("") { SandboxRunFrame.encode(it) + "\n" }
                return SandboxStream(frames.byteInputStream(), ByteArrayOutputStream()) {}
            }
        }
        val grants = object : CallGrantIssuer {
            override suspend fun createCallGrant(principal: Principal, lifetimeMs: Long): CallGrantReply = error("unused")
            override suspend fun extendCallGrant(grant: String, lifetimeMs: Long) = Unit
            override suspend fun deleteCallGrant(grant: String) {
                grantEnded.complete(Unit)
            }
        }
        var isHandedOut = false
        val transport = BrokerTransport { method, _, _ ->
            if (method != BrokerMethod.TRIGGER_NEXT) return@BrokerTransport JsonPrimitive(true)
            if (isHandedOut) awaitCancellation()
            isHandedOut = true
            JsonArray(listOf(script.toJson()))
        }
        val loop = launch(Dispatchers.Default) { TriggerRunner(this, transport, grants, tracker, sandboxes, { error(it) }).loop() }
        withTimeout(5_000) {
            assertEquals(EgressTracker.ActiveCall("curl example.com", "run1"), duringRun.await())
            grantEnded.await()
        }
        assertNull(tracker.currentCall(SandboxSlot.OFFLINE1))
        loop.cancelAndJoin()
    }

    @Test fun aWebhookIsRefusedWhenAnyAddressIsPrivate() {
        val public = InetAddress.getByAddress(byteArrayOf(8, 8, 8, 8))
        val private = InetAddress.getByAddress(byteArrayOf(192.toByte(), 168.toByte(), 1, 9))
        TriggerRunner.requireAllowedAddresses(null, listOf(public))
        assertFailsWith<IllegalArgumentException> { TriggerRunner.requireAllowedAddresses(null, listOf(public, private)) }
        assertFailsWith<IllegalArgumentException> { TriggerRunner.requireAllowedAddresses(null, emptyList()) }
    }

    @Test fun aWebhookMayReachAPrivateAddressTheOwnerAllowedByName() {
        val site = assertIs<SitePatternResult.Valid>(SitePattern.parse("nas.local")).pattern
        TriggerRunner.requireAllowedAddresses(site, listOf(InetAddress.getByAddress(byteArrayOf(192.toByte(), 168.toByte(), 1, 9))))
    }

    @Test fun aWebhookWhoseHostResolvesToAPrivateAddressSendsNothingAndReportsAnError() {
        val private = InetAddress.getByAddress(byteArrayOf(192.toByte(), 168.toByte(), 1, 9))
        assertEquals(ReceivedWebhook(requests = 0, outcomes = listOf("error")), postToLocalServer(allowedSite = null) { listOf(private) })
    }

    @Test fun aWebhookToAnAllowedAddressIsSentAndReportsSuccess() {
        val site = assertIs<SitePatternResult.Valid>(SitePattern.parse("nas.local")).pattern
        val private = InetAddress.getByAddress(byteArrayOf(192.toByte(), 168.toByte(), 1, 9))
        assertEquals(ReceivedWebhook(requests = 1, outcomes = listOf("ok")), postToLocalServer(allowedSite = site) { listOf(private) })
    }

    private data class ReceivedWebhook(val requests: Int, val outcomes: List<String>)

    private fun postToLocalServer(allowedSite: SitePattern?, resolve: (String) -> List<InetAddress>): ReceivedWebhook {
        val requests = AtomicInteger()
        val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.createContext("/") { exchange ->
            requests.incrementAndGet()
            exchange.sendResponseHeaders(204, -1)
            exchange.close()
        }
        server.start()
        try {
            val url = "http://127.0.0.1:${server.address.port}/"
            val webhook = TriggerRun.Webhook("run1", "t1", "Parcels", url, WebhookDelivery("id", 1, "{}", "signature"), allowedSite)
            val outcomes = mutableListOf<String>()
            runTest {
                val reported = CompletableDeferred<Unit>()
                var isHandedOut = false
                val transport = BrokerTransport { method, params, _ ->
                    if (method == BrokerMethod.TRIGGER_RESULT) {
                        outcomes += params.getValue("outcome").jsonPrimitive.content
                        reported.complete(Unit)
                        return@BrokerTransport JsonPrimitive(true)
                    }
                    if (isHandedOut) awaitCancellation()
                    isHandedOut = true
                    JsonArray(listOf(webhook.toJson()))
                }
                val tracker = EgressTracker(EgressPolicyClient.Closed, { error(it) })
                val loop = launch { TriggerRunner(this, transport, NoCallGrants, tracker, recordFailure = {}, resolve = resolve).loop() }
                reported.await()
                loop.cancelAndJoin()
            }
            return ReceivedWebhook(requests.get(), outcomes)
        } finally {
            server.stop(0)
        }
    }

    private object NoCallGrants : CallGrantIssuer {
        override suspend fun createCallGrant(principal: Principal, lifetimeMs: Long): CallGrantReply = error("unused")
        override suspend fun extendCallGrant(grant: String, lifetimeMs: Long) = error("unused")
        override suspend fun deleteCallGrant(grant: String) = error("unused")
    }
}
