package app.receptor.broker

import app.receptor.broker.modules.DiscoveredPackage
import app.receptor.broker.modules.DiscoveredService
import app.receptor.broker.modules.ModuleClient
import app.receptor.broker.modules.ModuleEndpoint
import app.receptor.broker.modules.ModuleLink
import app.receptor.broker.modules.ModulePacket
import app.receptor.broker.modules.ModuleTransaction
import app.receptor.broker.phone.TextsAccess
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import receptor.core.modules.ModuleAbility
import receptor.core.modules.ModuleInterface.Standard
import receptor.core.modules.ModuleProtocol
import receptor.core.modules.texts.TextsCall
import receptor.core.modules.texts.TextsReply
import receptor.core.modules.texts.TextsRequest
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals

class TextsWatchTest {
    @Test fun `the watch is registered again after its connection is lost and another call reconnects`() = runBlocking<Unit> {
        Fixture().use {
            it.access.refreshWatch().join()
            it.access.refreshWatch().join()
            assertEquals(1, it.watches.size)

            it.loseConnection()
            it.client.call(TextsCall.QUERY, QUERY)
            it.access.refreshWatch().join()

            assertEquals(2, it.watches.size)
            assertEquals(2, it.links.size)
            assertEquals(listOf("Module watch lost"), it.failures.toList())
        }
    }

    @Test fun `losing a connection that holds no watch leaves no watch line`() = runBlocking<Unit> {
        Fixture().use {
            it.client.call(TextsCall.QUERY, QUERY)

            it.loseConnection()

            assertEquals(emptyList(), it.failures.toList())
        }
    }

    private class Link : ModuleLink {
        override val ended = CompletableDeferred<Unit>()
        override suspend fun transact(request: ModuleTransaction): ModulePacket {
            val reply = when (request.code) {
                TextsCall.QUERY.code -> TextsCall.QUERY.encodeReply(TextsReply.Rows(emptyList()))
                else -> TextsCall.WATCH.encodeReply(TextsReply.Empty)
            }
            return ModulePacket(ModuleProtocol.ACCEPTED, reply)
        }
        override fun close() { ended.complete(Unit) }
    }

    private class Fixture : AutoCloseable {
        private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        private val endpoint = buildEndpoint()
        val links = CopyOnWriteArrayList<Link>()
        val watches = CopyOnWriteArrayList<Link>()
        val failures = CopyOnWriteArrayList<String>()
        val client = ModuleClient(scope, { endpoint.takeIf { found -> found.standard == it } }, { true },
            { Link().also(links::add) }, failures::add)
        val access = TextsAccess(scope, { endpoint }, { _, _ -> true }, { client }) {
            client.call(TextsCall.WATCH, TextsRequest.Empty) {}.connectionEnded.also { watches += links.last() }
        }

        suspend fun loseConnection() {
            links.last().ended.complete(Unit)
            withTimeout(WAIT_MS) { scope.coroutineContext.job.children.toList().joinAll() }
        }

        override fun close() { scope.cancel() }
    }

    companion object {
        private const val WAIT_MS = 2_000L
        private val QUERY = TextsRequest.Query("content://sms/inbox", listOf("body"), null, emptyList(), 1)

        private fun buildEndpoint(): ModuleEndpoint {
            val pkg = "example.texts"
            val pins = setOf("0".repeat(64))
            return ModuleEndpoint(Standard.TEXTS, DiscoveredService(pkg, true, ModuleProtocol.BIND_PERMISSION, 1, "$pkg.Service"),
                DiscoveredPackage(pkg, "Texts", pins, emptyList(), false, 1, 1), pins, ModuleAbility.Tier.OUTBOUND)
        }
    }
}
