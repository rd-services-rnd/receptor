package app.receptor.broker

import app.receptor.broker.modules.DiscoveredPackage
import app.receptor.broker.modules.DiscoveredService
import app.receptor.broker.modules.ModuleClient
import app.receptor.broker.modules.ModuleEndpoint
import app.receptor.broker.modules.ModuleLink
import app.receptor.broker.modules.ModulePacket
import app.receptor.broker.modules.ModuleTransaction
import app.receptor.broker.pin.AppPinUse
import app.receptor.broker.pin.LockPinDeletion
import app.receptor.broker.pin.LockPinUse
import app.receptor.broker.pin.ScreenPin
import app.receptor.broker.pin.ScreenUnlock
import app.receptor.broker.risk.Risks
import app.receptor.broker.screen.ScreenPinEntry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import receptor.core.Clock
import receptor.core.Exit
import receptor.core.apps.SystemPackages
import receptor.core.audit.AuditAction
import receptor.core.cli.Caller
import receptor.core.cli.CommandFailure
import receptor.core.cli.CommandRegistry
import receptor.core.cli.Io
import receptor.core.cli.Reason
import receptor.core.cli.Reasons
import receptor.core.cli.StdinLimit
import receptor.core.files.PathKindResult
import receptor.core.modules.ModuleAbility
import receptor.core.modules.ModuleInterface.Standard
import receptor.core.modules.ModuleProtocol
import receptor.core.modules.pin.PinCall
import receptor.core.modules.pin.PinPlacement
import receptor.core.modules.pin.PinReply
import receptor.core.modules.pin.PinTarget
import receptor.core.modules.screen.Bounds
import receptor.core.modules.screen.Node
import receptor.core.modules.screen.NodeFlag
import receptor.core.modules.screen.NodeRef
import receptor.core.modules.screen.ScreenCall
import receptor.core.modules.screen.ScreenPinMask
import receptor.core.modules.screen.ScreenReply
import receptor.core.modules.screen.ScreenRequest
import receptor.core.modules.screen.Window
import receptor.core.modules.screen.WindowType
import receptor.core.policy.Answer
import receptor.core.policy.RiskyAbilityId
import receptor.core.screen.PinTypingHold
import receptor.core.screen.UnlockResult
import java.io.OutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PinCommandRoutingTest {
    @Test fun approvedPinTravelsOnlyBetweenTheModules() = runBlocking {
        Fixture().use { f ->
            assertEquals(Exit.OK, f.run("pin"))
            assertEquals(listOf("find", "ask", "find", "prepare", "handoff"), f.events)
            assertEquals(emptyList(), f.prepared.single().keys)
            assertTrue(f.stdout.contains("typed") && !f.stdout.contains(PIN))
            assertTrue(f.audit.single().second.endsWith("approved with fingerprint"))
        }
    }

    @Test fun leavesDeclinedAndUnansweredRequestsToTheApprovalEntryWithoutReleasingThePin() = runBlocking {
        for ((answer, reason) in listOf(Answer.DECLINED to Reason.DECLINED, Answer.NO_ANSWER to Reason.NO_ANSWER, Answer.PAUSED to Reason.PAUSED)) {
            Fixture().use { f ->
                f.answer = answer
                assertEquals(reason.exit, f.run("pin"))
                assertEquals(listOf("find", "ask"), f.events)
                assertTrue(f.stderr.contains(reason.key))
                assertEquals(emptyList(), f.audit)
            }
        }
    }

    @Test fun aScreenProviderWithoutACapabilityNeverTypesAPin() = runBlocking {
        Fixture().use { f ->
            f.ask = false
            f.returnsSink = false
            assertEquals(Exit.UNAVAILABLE, f.run("pin"))
            assertEquals(listOf("find", "prepare"), f.events)
        }
    }

    @Test fun anyTimeAppPinTypesWithNoPrompt() = runBlocking {
        Fixture().use { f ->
            f.ask = false
            assertEquals(Exit.OK, f.run("pin"))
            assertEquals(listOf("find", "prepare", "handoff"), f.events)
            assertTrue(f.audit.single().second.endsWith("allowed any time"))
        }
    }

    @Test fun doesNotReleaseThroughAProviderThatChangedDuringApproval() = runBlocking {
        Fixture().use { f ->
            f.replaceProviderOnApproval = true
            assertEquals(Exit.UNAVAILABLE, f.run("pin"))
            assertEquals(listOf("find", "ask", "find"), f.events)
            assertTrue(f.stderr.contains("unavailable"))
        }
    }

    @Test fun unlockSwitchOffWakesAndAsksWithoutReleasingAPin() = runBlocking {
        Fixture(LOCK).use { f ->
            assertEquals(Exit.OK, f.run("unlock"))
            assertEquals(listOf("wake-and-ask"), f.events)
        }
    }

    @Test fun aConfiguredPinRefusesAnAgentWithoutTheAbilityBeforeWakingOrAsking() = runBlocking {
        Fixture(LOCK).use { f ->
            f.configured = true
            assertEquals(Exit.DENIED, f.run("unlock"))
            assertTrue(f.stderr.contains("Only an agent the owner gave this ability"))
            assertTrue(f.events.isEmpty())
            assertFalse(f.woke)
        }
    }

    @Test fun unlockSwitchOnTypesWithoutAsking() = runBlocking {
        Fixture(LOCK).use { f ->
            f.allowUnlock = true
            assertEquals(Exit.OK, f.run("unlock"))
            assertEquals(listOf("find", "prepare", "handoff"), f.events)
            assertEquals((2..11).map { NodeRef(SNAPSHOT, it) }, f.prepared.single().keys)
            assertTrue(f.stdout.contains("unlocked") && !f.stdout.contains(PIN))
            assertTrue(f.audit.single().second.endsWith("allowed any time"))
        }
    }

    @Test fun turningOffUnlockSavesTheSwitchBeforeForgettingTheLockScreenPin() = runBlocking {
        Fixture(LOCK).use { f ->
            f.allowUnlock = true
            val deletion = LockPinDeletion(f.scope, f.client) { error(it) }
            Risks.turnOff(RiskyAbilityId.UNLOCK_PIN, f.allowUnlock, saveOff = {
                f.allowUnlock = false
                f.events += "off"
            }, deleteBasePin = { false }, forgetModulePin = { deletion.forgetAfterSwitchOff(f.client.findPinProvider()) })
            deletion.awaitPending()
            assertEquals(listOf("off", "forget"), f.events)
            assertEquals(listOf(PinTarget.LOCK_SCREEN), f.forgotten)
        }
    }

    @Test fun turningOffUnlockDeletesTheOldBrokerPinBeforeAskingTheModule() = runBlocking {
        Fixture(LOCK).use { f ->
            f.allowUnlock = true
            val deletion = LockPinDeletion(f.scope, f.client) { error(it) }
            val forgottenAfterBasePinDeleted = mutableListOf<Boolean>()
            Risks.turnOff(RiskyAbilityId.UNLOCK_PIN, f.allowUnlock, saveOff = {
                f.allowUnlock = false
                f.events += "off"
            }, deleteBasePin = {
                f.events += "delete base"
                true
            }, forgetModulePin = { isBasePinDeleted ->
                forgottenAfterBasePinDeleted += isBasePinDeleted
                deletion.forgetAfterSwitchOff(f.client.findPinProvider())
            })
            deletion.awaitPending()
            assertEquals(listOf("off", "delete base", "forget"), f.events)
            assertEquals(listOf(true), forgottenAfterBasePinDeleted)
        }
    }

    @Test fun turningOffAnotherSwitchKeepsEveryPin() {
        val events = mutableListOf<String>()
        assertTrue(Risks.turnOff(RiskyAbilityId.PASSWORDS, true, saveOff = { events += "off" },
            deleteBasePin = { events += "delete base"; true }, forgetModulePin = { events += "forget" }))
        assertEquals(listOf("off"), events)
    }

    @Test fun unavailablePinProviderLeavesTheSwitchOffAndLogsTheFailure() = runBlocking {
        Fixture(LOCK).use { f ->
            f.allowUnlock = true
            f.hasPinProvider = false
            val failures = mutableListOf<String>()
            val deletion = LockPinDeletion(f.scope, f.client, failures::add)
            Risks.turnOff(RiskyAbilityId.UNLOCK_PIN, f.allowUnlock,
                saveOff = { f.allowUnlock = false }, deleteBasePin = { false }, forgetModulePin = { deletion.forgetAfterSwitchOff(f.client.findPinProvider()) })
            deletion.awaitPending()
            assertFalse(f.allowUnlock)
            assertEquals(listOf("Could not forget the module lock-screen PIN"), failures)
        }
    }

    private class Fixture(private val pkg: String = APP) : AutoCloseable {
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        var hasPinProvider = true
        var returnsSink = true
        var replaceProviderOnApproval = false
        private var pinProvider = endpoint(Standard.SCREEN_PIN, "example.pin")
        var ask = true
        var answer = Answer.APPROVED
        var allowUnlock = false
        var configured = false
        var woke = false
        private var locked = pkg == LOCK
        val events = mutableListOf<String>()
        val audit = mutableListOf<Triple<AuditAction, String, String>>()
        val prepared = mutableListOf<ScreenRequest.PreparePin>()
        private val sink = java.lang.reflect.Proxy.newProxyInstance(
            android.os.IBinder::class.java.classLoader, arrayOf(android.os.IBinder::class.java),
        ) { _, _, _ -> error("The broker must never call the sink") } as android.os.IBinder
        val forgotten = mutableListOf<String>()
        val stdout = StringBuilder()
        val stderr = StringBuilder()
        private val snapshot = ScreenReply.Snapshot(SNAPSHOT, nodes(pkg), listOf(
            Window(1, WindowType.APPLICATION, pkg, true, emptyList(), emptyList()),
        ))
        private val screenProvider = endpoint(Standard.SCREEN, "example.screen")
        val client = ModuleClient(scope, { if (it == Standard.SCREEN) screenProvider else pinProvider.takeIf { hasPinProvider } }, { true },
            { provider ->
                object : ModuleLink {
                    override val ended = CompletableDeferred<Unit>()
                    override suspend fun transact(request: ModuleTransaction): ModulePacket =
                        if (provider.standard == Standard.SCREEN) screen(request) else pinProvider(request)
                    override fun close() { ended.complete(Unit) }
                }
            }, { error(it) })

        private val pinEntry = ScreenPinEntry(client, PinTypingHold(), ScreenPinMask("example.broker"))
        private val appPin = AppPinUse(pinEntry, { pinEntry.snapshot(pkg) }, { "Example" }, { _, _ -> },
            { _, label, app ->
                assertEquals("My PIN", label)
                assertEquals("Example", app)
                events += "ask"
                if (replaceProviderOnApproval) pinProvider = endpoint(Standard.SCREEN_PIN, "example.replacement")
                toRefusal(answer)
            }, {}, { _, _ -> }, { _, action, detail, outcome -> audit += Triple(action, detail, outcome) })

        private val lockPin = LockPinUse(pinEntry, { configured }, { woke = true }, { allowUnlock }, { locked }, { pinEntry.snapshot(pkg) }, {
            assertTrue(allowUnlock && locked)
        }, { !locked }, {
            events += "wake-and-ask"
            UnlockResult.OWNER_UNLOCKED
        }, { _, action, detail, outcome -> audit += Triple(action, detail, outcome) }, { _, detail ->
            audit += Triple(AuditAction.RISK_USED, detail, "ok")
        })
        private val commands = CommandRegistry({}, { null }).apply {
            add(ScreenPin(appPin::type))
            add(ScreenUnlock(lockPin::unlock))
        }

        private val io = object : Io {
            override val clock = Clock { 0L }
            override val cwd = "/work"
            override val home = "/work"
            override suspend fun err(text: String) { stderr.append(text) }
            override suspend fun out(text: String) { stdout.append(text) }
            override suspend fun stdin(): ByteArray = error("No input")
            override suspend fun copyStdin(to: OutputStream, limit: StdinLimit): Long = error("No input")
            override suspend fun readPathKind(path: String): PathKindResult = error("No file lookup")
            override suspend fun writeFile(path: String, data: ByteArray): String = error("No file output")
        }

        suspend fun run(command: String): Int =
            commands.dispatch(listOf("screen", command, "--json"), Caller("agent", "Agent", ""), io)

        private fun screen(request: ModuleTransaction): ModulePacket = when (request.code) {
            ScreenCall.SNAPSHOT.code -> {
                val args = ScreenCall.SNAPSHOT.parseRequest(request.json)
                assertEquals(pkg, args.packageName)
                assertTrue(args.keyboard)
                ok(ScreenCall.SNAPSHOT.encodeReply(snapshot))
            }
            ScreenCall.PREPARE_PIN.code -> {
                events += "prepare"
                val args = ScreenCall.PREPARE_PIN.parseRequest(request.json)
                assertEquals(pkg, args.packageName)
                assertEquals(NodeRef(SNAPSHOT, 1), args.field)
                prepared += args
                ModulePacket(ModuleProtocol.ACCEPTED, "{}", proxy = sink.takeIf { returnsSink })
            }
            else -> error("Unexpected Screen call")
        }

        private fun pinProvider(request: ModuleTransaction): ModulePacket = when (request.code) {
            PinCall.FIND_PIN_PLACE.code -> {
                events += "find"
                val args = PinCall.FIND_PIN_PLACE.parseRequest(request.json)
                val place = checkNotNull(PinPlacement.find(args))
                ok(PinCall.FIND_PIN_PLACE.encodeReply(PinReply.Place(place.field.toField(), place.keys.map(Node::id),
                    "My PIN", pkg != LOCK && ask, "example-place")))
            }
            PinCall.TYPE_PIN.code -> {
                events += "handoff"
                assertTrue(request.pinSink === sink)
                assertEquals("""{"place":"example-place"}""", request.json)
                locked = false
                ok("{}")
            }
            PinCall.FORGET_PIN.code -> {
                events += "forget"
                assertFalse(allowUnlock)
                forgotten += PinCall.FORGET_PIN.parseRequest(request.json).target
                ok(PinCall.FORGET_PIN.encodeReply(PinReply.Empty))
            }
            else -> error("Unexpected PIN call")
        }

        override fun close() { scope.cancel() }
    }

    companion object {
        private fun toRefusal(answer: Answer): CommandFailure? = when (answer) {
            Answer.APPROVED -> null
            Answer.DECLINED -> Reasons.fail(Reason.DECLINED, "The owner said no.")
            Answer.NO_ANSWER -> Reasons.fail(Reason.NO_ANSWER, "The owner didn't answer.")
            Answer.PAUSED -> Reasons.fail(Reason.PAUSED, "Receptor is paused.")
        }

        private const val APP = "example.app"
        private const val LOCK = SystemPackages.SYSTEM_UI
        private const val PIN = "0325"
        private const val SNAPSHOT = "snapshot"
        private val BOUNDS = Bounds(0, 0, 100, 100)

        private fun nodes(pkg: String): List<Node> {
            val field = Node(1, null, pkg, BOUNDS, setOf(NodeFlag.VISIBLE, NodeFlag.PASSWORD, NodeFlag.EDITABLE, NodeFlag.FOCUSED))
            if (pkg != LOCK) return listOf(field)
            return listOf(field) + ('0'..'9').map { digit ->
                Node(digit.digitToInt() + 2, null, pkg, BOUNDS, setOf(NodeFlag.VISIBLE), res = "$pkg:id/key$digit")
            }
        }

        private fun endpoint(standard: Standard, pkg: String): ModuleEndpoint {
            val digests = setOf("0".repeat(64))
            return ModuleEndpoint(standard, DiscoveredService(pkg, true, ModuleProtocol.BIND_PERMISSION, 1, "$pkg.Service"),
                DiscoveredPackage(pkg, "Module", digests, emptyList(), false, 1, 1), digests, ModuleAbility.Tier.ACT)
        }

        private fun ok(json: String) = ModulePacket(ModuleProtocol.ACCEPTED, json)
    }
}
