package app.receptor.broker.modules

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import receptor.core.Exit
import receptor.core.wire.EgressHostCall
import receptor.core.cli.CommandFailure
import receptor.core.cli.Reason
import receptor.core.modules.ModuleAbility
import receptor.core.modules.ModuleInterface.Standard
import receptor.core.modules.ModuleProtocol
import receptor.core.modules.places.PlacesCall
import receptor.core.modules.places.PlacesEvent
import receptor.core.modules.places.PlacesFence
import receptor.core.modules.places.PlacesRequest
import receptor.core.modules.screen.ScreenCall
import receptor.core.modules.screen.ScreenRefusal
import receptor.core.modules.screen.ScreenRequest
import receptor.core.modules.screen.ScreenSetup
import app.receptor.broker.screen.ScreenSetupReader
import receptor.core.modules.screen.Selector
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ModuleClientTest {
    @Test fun leaseCallbacksStopAtRevocationAndCloseDoesNotSendABinder() = runBlocking {
        Fixture().use { fixture ->
            val endpoint = checkNotNull(fixture.endpoint).copy(standard = Standard.CODE)
            fixture.endpoint = endpoint
            fixture.response = { ModulePacket(ModuleProtocol.ACCEPTED, "{}") }
            fixture.client.callLease(endpoint, "open") { call, json -> call.key + json }
            val open = checkNotNull(fixture.lastRequest)
            assertEquals(110, open.code)
            val callback = checkNotNull(open.egress)
            assertEquals("policy{}", callback(EgressHostCall.POLICY, "{}"))
            fixture.client.callLease(endpoint, "close")
            val close = checkNotNull(fixture.lastRequest)
            assertEquals(111, close.code)
            assertEquals(null, close.egress)
            fixture.endpoint = null
            fixture.client.onModulesChanged()
            assertFailsWith<IllegalStateException> { callback(EgressHostCall.ASK, "{}") }
            Unit
        }
    }

    @Test fun placesOnlyDeliversRegisteredFencesWhileApproved() = runBlocking {
        Fixture().use { fixture ->
            val endpoint = checkNotNull(fixture.endpoint).copy(standard = Standard.PLACES)
            fixture.endpoint = endpoint.copy(approvedTier = ModuleAbility.Tier.READ)
            val args = PlacesRequest(listOf(PlacesFence(7, 10.5, -30.0, 150.0)), null)
            val received = mutableListOf<PlacesEvent>()
            assertFailsWith<CommandFailure> { fixture.client.watchPlaces(args) { received.add(it) } }
            assertEquals(0, fixture.binds.get())
            fixture.endpoint = endpoint
            fixture.response = { ModulePacket(ModuleProtocol.ACCEPTED, "{}") }
            val ended = fixture.client.watchPlaces(args) { received.add(it) }
            val request = checkNotNull(fixture.lastRequest)
            assertEquals(args, PlacesCall.parseRequest(request.json))
            val receive = checkNotNull(request.onEvent)
            val event = """{"crossing":{"id":7,"entering":true},"fix":null}"""
            assertFailsWith<IllegalArgumentException> { receive(event.replace("7", "8")) }
            receive(event)
            fixture.endpoint = null
            fixture.client.onModulesChanged()
            receive(event)
            assertTrue(ended.isCompleted)
            assertEquals(listOf<PlacesEvent>(PlacesEvent.Crossing(7, true)), received)
        }
    }

    @Test fun signerMismatchPreventsBinding() = runBlocking {
        Fixture().use {
            it.isCurrent = false
            assertEquals(Reason.UNAVAILABLE, assertFailsWith<CommandFailure> { it.front() }.refusal)
            assertEquals(0, it.binds.get())
            assertEquals(0, it.calls.get())
        }
    }

    @Test fun changedPackageWhileBindingPreventsTheTransaction() = runBlocking {
        Fixture().use {
            it.onBind = { it.isCurrent = false }
            assertEquals(Reason.UNAVAILABLE, assertFailsWith<CommandFailure> { it.front() }.refusal)
            assertEquals(0, it.calls.get())
            withTimeout(TEST_TIMEOUT_MS) { it.closed.await() }
        }
    }

    @Test fun acceptedDataAndRefusalsAreMappedAtTheBoundary() = runBlocking {
        Fixture().use {
            assertEquals("example.front", it.front())
            it.response = { ModulePacket(ModuleProtocol.REFUSED, ScreenRefusal.MOVED.encode()) }
            assertEquals(Reason.FAILED, assertFailsWith<CommandFailure> { it.front() }.refusal)
            it.response = { ModulePacket(ModuleProtocol.ACCEPTED, " ".repeat(ModuleProtocol.REPLY_MAX_BYTES + 1)) }
            assertEquals(Reason.UNAVAILABLE, assertFailsWith<CommandFailure> { it.front() }.refusal)
            assertEquals(1, it.binds.get())
        }
    }

    @Test fun onlyAnUnsupportedActivityCallSuggestsUpdatingScreen() = runBlocking {
        Fixture().use {
            suspend fun launch() = it.client.call(ScreenCall.OPEN_ACTIVITY, ScreenRequest.TargetApp("example.app"))
            it.response = { throw UnsupportedModuleCall() }
            val unsupported = assertFailsWith<CommandFailure> { launch() }
            assertEquals(Reason.UNAVAILABLE, unsupported.refusal)
            assertEquals("Update Receptor Screen, or open Receptor and try again.", unsupported.hint)
            it.response = { ModulePacket(ModuleProtocol.REFUSED, ScreenRefusal.UNAVAILABLE.encode()) }
            assertEquals(null, assertFailsWith<CommandFailure> { launch() }.hint)
            it.response = { throw UnsupportedModuleCall() }
            assertEquals(null, assertFailsWith<CommandFailure> { it.front() }.hint)
        }
    }

    @Test fun `Screen's setup is unknown unless Screen itself says what is saved`() = runBlocking {
        Fixture().use {
            val setup = ScreenSetupReader(it.client) {}
            for ((word, expected) in mapOf(
                "saved" to ScreenSetup.FINISHED,
                "not_saved" to ScreenSetup.NEEDS_AVOID_LIST,
                "unreadable" to ScreenSetup.NEEDS_AVOID_LIST,
                "later" to ScreenSetup.UNKNOWN,
            )) {
                it.response = { ModulePacket(ModuleProtocol.ACCEPTED, """{"version":1,"avoidList":"$word"}""") }
                assertEquals(expected, setup.read(), word)
            }
            it.response = { throw UnsupportedModuleCall() }
            assertEquals(ScreenSetup.UNKNOWN, setup.read())
            it.response = { ModulePacket(ModuleProtocol.REFUSED, ScreenRefusal.UNAVAILABLE.encode()) }
            assertEquals(ScreenSetup.UNKNOWN, setup.read())
        }
    }

    @Test fun deadlineDropsTheBindingAndLateReply() = runBlocking {
        Fixture().use {
            it.response = { awaitCancellation() }
            val request = ScreenRequest.WaitFor("example.front", Selector(text = "Ready"), 1, false)
            val failure = assertFailsWith<CommandFailure> { it.client.call(ScreenCall.WAIT_FOR, request) }
            assertEquals(Exit.TIMEOUT, failure.code)
            withTimeout(TEST_TIMEOUT_MS) { it.closed.await() }
            assertEquals(1, it.calls.get())
        }
    }

    @Test fun revocationEndsAnOutstandingCallAndUnbinds() = runBlocking {
        Fixture().use {
            val started = CompletableDeferred<Unit>()
            it.response = { started.complete(Unit); awaitCancellation() }
            val answer = async { assertFailsWith<CommandFailure> { it.front() } }
            withTimeout(TEST_TIMEOUT_MS) { started.await() }
            it.endpoint = null
            it.client.onModulesChanged()
            assertEquals(Reason.UNAVAILABLE, withTimeout(TEST_TIMEOUT_MS) { answer.await() }.refusal)
            withTimeout(TEST_TIMEOUT_MS) { it.closed.await() }
            assertTrue(it.closed.isCompleted)
        }
    }

    private class Fixture : AutoCloseable {
        @Volatile var lastRequest: ModuleTransaction? = null
        private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        @Volatile var endpoint: ModuleEndpoint? = ModuleEndpoint(
            Standard.SCREEN,
            DiscoveredService("example.screen", true, ModuleProtocol.BIND_PERMISSION, 1, "example.screen.Screen"),
            DiscoveredPackage("example.screen", "Screen", setOf("0".repeat(64)), emptyList(), false, 1, 1),
            setOf("0".repeat(64)),
            ModuleAbility.Tier.ACT,
        )
        @Volatile var isCurrent = true
        @Volatile var onBind: () -> Unit = {}
        @Volatile var response: suspend () -> ModulePacket = { ModulePacket(ModuleProtocol.ACCEPTED, """{"package":"example.front"}""") }
        val binds = AtomicInteger()
        val calls = AtomicInteger()
        val closed = CompletableDeferred<Unit>()
        val client = ModuleClient(scope, { endpoint }, { isCurrent }, {
            binds.incrementAndGet()
            onBind()
            object : ModuleLink {
                override val ended = CompletableDeferred<Unit>()
                override suspend fun transact(request: ModuleTransaction): ModulePacket {
                    lastRequest = request
                    calls.incrementAndGet()
                    return response()
                }
                override fun close() { closed.complete(Unit) }
            }
        }, {})

        suspend fun front(): String? = client.call(ScreenCall.FRONT_APP, ScreenRequest.Empty).value.packageName

        override fun close() { scope.cancel() }
    }

    companion object {
        private const val TEST_TIMEOUT_MS = 4_000L
    }
}
