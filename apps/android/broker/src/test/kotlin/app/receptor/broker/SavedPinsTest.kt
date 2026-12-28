package app.receptor.broker

import app.receptor.broker.modules.DiscoveredPackage
import app.receptor.broker.modules.DiscoveredService
import app.receptor.broker.modules.ModuleClient
import app.receptor.broker.modules.ModuleEndpoint
import app.receptor.broker.modules.ModuleLink
import app.receptor.broker.modules.ModulePacket
import app.receptor.broker.modules.ModuleTransaction
import app.receptor.broker.pin.SavedPins
import app.receptor.broker.pin.StatusPins
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import receptor.core.modules.ModuleAbility.Tier
import receptor.core.modules.ModuleInterface.Standard
import receptor.core.modules.ModuleProtocol
import receptor.core.modules.pin.PinCall
import receptor.core.modules.pin.PinRefusal
import receptor.core.modules.pin.SavedPinList
import receptor.core.policy.RiskLevel
import receptor.core.policy.RiskSummary
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class SavedPinsTest {
    @Test fun readsThePinsPinUnlockHoldsAndAsksForNothingElse() = runBlocking {
        Fixture().use { fixture ->
            val list = assertIs<SavedPinList.Listed>(fixture.savedPins.read())
            assertEquals(listOf("example.bank", "example.broker"), list.listAppPackages())
            assertEquals(listOf(PinCall.LIST_PINS.code to "{}"), fixture.requests)
            assertTrue(fixture.failures.isEmpty())
        }
    }

    @Test fun aPinSavedInPinUnlockShowsInTheRiskReasons() = runBlocking {
        Fixture().use { fixture ->
            val reasons = RiskSummary.listReasons(emptyList(), { it.key }, fixture.savedPins.read(), { "Label of $it" }, emptyList())
            assertEquals(
                listOf("PIN saved for Label of example.bank" to RiskLevel.SEVERE, "PIN saved for Label of example.broker" to RiskLevel.SEVERE),
                reasons,
            )
            assertEquals(
                "example.bank, example.broker: `receptor screen pin` types the saved PIN on their PIN screen",
                StatusPins.toLine(fixture.savedPins.read()) { it },
            )
        }
    }

    @Test fun noApprovedProviderIsItsOwnStateAndMakesNoCall() = runBlocking {
        Fixture().use { fixture ->
            fixture.destination = null
            assertEquals(SavedPinList.NoProvider, fixture.savedPins.read())
            fixture.destination = fixture.endpoint.copy(approvedTier = Tier.READ)
            assertEquals(SavedPinList.NoProvider, fixture.savedPins.read())
            assertTrue(fixture.requests.isEmpty())
            assertTrue(fixture.failures.isEmpty())
            assertEquals(null, StatusPins.toLine(SavedPinList.NoProvider) { it })
        }
    }

    @Test fun aRefusedCallIsFailedAndLeavesOneStableLogLine() = runBlocking {
        Fixture().use { fixture ->
            fixture.respond = ModulePacket(ModuleProtocol.REFUSED, PinRefusal.FAILED.encode())
            assertEquals(SavedPinList.Failed, fixture.savedPins.read())
            assertEquals(listOf("Could not list saved PINs from the PIN Unlock module"), fixture.failures)
        }
    }

    @Test fun aReplyBeyondTheEntryLimitIsFailedNotCut() = runBlocking {
        Fixture().use { fixture ->
            fixture.respond = accepted((1..129).joinToString(",") { """{"target":"example.app$it","ask":true}""" })
            assertEquals(SavedPinList.Failed, fixture.savedPins.read())
            assertTrue(fixture.failures.contains("Could not list saved PINs from the PIN Unlock module"))
        }
    }

    @Test fun anUnreadableListAddsASevereReasonAndAStatusNote() = runBlocking {
        val reasons = RiskSummary.listReasons(emptyList(), { it.key }, SavedPinList.Failed, { it }, emptyList())
        assertEquals(listOf(RiskSummary.SAVED_PINS_UNREADABLE to RiskLevel.SEVERE), reasons)
        assertEquals(StatusPins.UNREADABLE, StatusPins.toLine(SavedPinList.Failed) { it })
    }

    private class Fixture : AutoCloseable {
        private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        private val signer = "0".repeat(64)
        val endpoint = ModuleEndpoint(
            Standard.SCREEN_PIN,
            DiscoveredService("example.pin", true, ModuleProtocol.BIND_PERMISSION, 1, "example.pin.Service"),
            DiscoveredPackage("example.pin", "PIN Unlock", setOf(signer), emptyList(), false, 1, 1),
            setOf(signer), Tier.ACT,
        )
        var destination: ModuleEndpoint? = endpoint
        val failures = mutableListOf<String>()
        val requests = mutableListOf<Pair<Int, String>>()
        var respond = accepted("""{"target":"example.bank","ask":true},{"target":"lock_screen","ask":false},{"target":"example.broker","ask":false}""")
        private val client = ModuleClient(scope, { destination }, { true }, {
            object : ModuleLink {
                override val ended = CompletableDeferred<Unit>()

                override suspend fun transact(request: ModuleTransaction): ModulePacket {
                    requests.add(request.code to request.json)
                    return respond
                }

                override fun close() = Unit
            }
        }, failures::add)
        val savedPins = SavedPins(client, failures::add)

        override fun close() { scope.cancel() }
    }

    private companion object {
        fun accepted(entries: String) = ModulePacket(ModuleProtocol.ACCEPTED, """{"pins":[$entries]}""")
    }
}
