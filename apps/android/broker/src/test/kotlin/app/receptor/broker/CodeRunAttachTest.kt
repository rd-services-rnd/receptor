package app.receptor.broker

import app.receptor.broker.agents.CallingAgent
import app.receptor.broker.commands.CommandAdmission
import app.receptor.broker.phone.LocalCommand
import app.receptor.broker.sandbox.AttachedCommandStream
import app.receptor.broker.sandbox.CodeAttachInbound
import app.receptor.broker.sandbox.CodeRunAttach
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import receptor.core.Clock
import receptor.core.Exit
import receptor.core.auth.CallGrants
import receptor.core.auth.Connection
import receptor.core.cli.Call
import receptor.core.cli.Command
import receptor.core.cli.CommandRegistry
import receptor.core.cli.Tier
import receptor.core.policy.AgentMode
import receptor.core.policy.AgentSettings
import receptor.core.policy.Policy
import receptor.core.policy.RiskyAbilityId
import receptor.core.policy.Sessions
import receptor.core.policy.Settings
import receptor.core.sandbox.CodeSandboxLimits
import receptor.core.sandbox.SandboxAssignment
import receptor.core.sandbox.SandboxSlot
import receptor.core.socket.SocketPlaces
import receptor.core.testIds
import receptor.core.wire.CodeAttach
import receptor.core.wire.CodeCommandHello
import receptor.core.wire.Frame
import receptor.core.wire.Wire
import java.io.Closeable
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CodeRunAttachTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val nowMs = AtomicLong(10_000L)
    private val clock = Clock { nowMs.get() }
    private val sessions = Sessions(clock)
    private val slotUid = 10_300
    private val assignment = SandboxAssignment(SandboxSlot.ONLINE1, slotUid, "assign1")
    private val connection = Connection("conn1", "client1", "Claude", "https://example.test/cb", "rg_conn1", 1_000L, 1_000L)

    private var liveConnection: Connection? = connection
    private var agentSettings: AgentSettings? = AgentMode.FULL_ACCESS.settings
    private var currentAssignment: SandboxAssignment? = assignment
    private var endpointCurrent = true
    private var agentPaused = false
    private var receptorPaused = false
    private val held = AtomicBoolean(false)
    private val failures = mutableListOf<String>()
    private val recorded = mutableListOf<String>()
    private var observedRisky = false
    private val commandStarted = CountDownLatch(1)
    private val releaseBlockedCommand = CompletableDeferred<Unit>()

    private val policy = Policy(
        confirmer = { error("Test command must not ask") },
        sessions = sessions,
        settings = object : Settings {
            override fun findAgent(connectionId: String) = if (connectionId == connection.id) agentSettings else null
            override fun isAgentPaused(connectionId: String) = connectionId == connection.id && agentPaused
            override val ownerName = "Sam"
        },
        clock = clock,
    )

    private val commands = CommandRegistry(failures::add, policy).apply {
        add(object : Command() {
            override val name = "probe"
            override val summary = "Probe"
            override val tier = Tier.METADATA

            override suspend fun run(call: Call): Int {
                observedRisky = CallingAgent.canUseRiskyAbility(RiskyAbilityId.READ_CODES)
                sessions.markUntrusted(call.caller.connectionId, "probe")
                call.out("${call.caller.connectionId}:${call.caller.callId}:${call.io.home}:${call.io.cwd}")
                return Exit.OK
            }
        })
        add(object : Command() {
            override val name = "hang"
            override val summary = "Hang"
            override val tier = Tier.METADATA

            override suspend fun run(call: Call): Int {
                commandStarted.countDown()
                releaseBlockedCommand.await()
                return Exit.OK
            }
        })
        add(LocalCommand("files hash", "<path>...", "SHA-256 of files"))
        add(LocalCommand("job list", "", "List background jobs"))
    }

    private val admission = CommandAdmission(
        callGrants = CallGrants(clock, testIds()),
        findConnectionForGrant = { liveConnection?.takeIf { c -> c.grant == it } },
        findAgent = { if (it == connection.id) agentSettings else null },
        findSandbox = { if (it == connection.id) currentAssignment else null },
        isAgentPaused = { it == connection.id && agentPaused },
        getOwnerName = { "Sam" },
        isPaused = { receptorPaused },
        findAgentPauseRefusal = policy::findAgentPauseRefusal,
        getCommands = { commands },
        recordCommand = { call, exit, _ -> recorded += "${call.command.name}:${call.caller.connectionId}:${call.caller.callId}:$exit" },
    )

    @AfterTest fun tearDown() {
        releaseBlockedCommand.complete(Unit)
        scope.cancel()
    }

    private class PipeFd : Closeable {
        val clientOut = PipedOutputStream()
        val serverIn = PipedInputStream(clientOut, 64 * 1024)
        val clientIn = PipedInputStream(64 * 1024)
        val serverOut = PipedOutputStream(clientIn)
        val closes = AtomicInteger(0)

        fun toStream() = AttachedCommandStream(serverIn, serverOut, ::close)

        fun sendLine(line: String) {
            clientOut.write((line + "\n").toByteArray(Charsets.UTF_8))
            clientOut.flush()
        }

        fun readFrames(): List<Frame> = clientIn.bufferedReader().readLines().map(Wire::decodeFrame)

        override fun close() {
            closes.incrementAndGet()
            runCatching { serverIn.close() }
            runCatching { serverOut.close() }
        }
    }

    private class Inbound(val fd: PipeFd?) : CodeAttachInbound<PipeFd> {
        val reads = mutableListOf<String>()

        override fun enforceInterface() { reads += "interface" }

        override fun readFileDescriptor(): PipeFd? = fd.also { reads += "fd" }
    }

    private fun createAttach(
        timeoutMs: Long = 60_000L,
        holdPollMs: Long = 20L,
        places: SocketPlaces = SocketPlaces(16),
        helloTimeoutMs: Long = 10_000L,
        onEnd: () -> Unit = {},
    ) = CodeRunAttach(
        parentScope = scope,
        admission = admission,
        clock = clock,
        connectionId = connection.id,
        connectionGrant = connection.grant,
        callId = "call9",
        assignment = assignment,
        approvedSlotUid = slotUid,
        isEndpointCurrent = { endpointCurrent },
        isAssignmentCurrent = { currentAssignment == assignment },
        slotHome = "/data/user/0/app.receptor.sandbox.online1/files/home",
        timeoutMs = timeoutMs,
        isHeld = { held.get() },
        openStream = PipeFd::toStream,
        onEnd = onEnd,
        holdPollMs = holdPollMs,
        places = places,
        helloTimeoutMs = helloTimeoutMs,
        recordFailure = { synchronized(failures) { failures += it } },
        recordEvent = {},
    )

    @Test fun enforcesCodeUidDescriptorPinAssignmentAndRunLifetime() {
        val attach = createAttach()
        try {
            assertNull(attach.openCommand(2, slotUid, Inbound(PipeFd())))

            val wrongUidInbound = Inbound(PipeFd())
            assertEquals(false, attach.openCommand(CodeAttach.OPEN_COMMAND_CODE, slotUid + 1, wrongUidInbound))
            assertEquals(emptyList(), wrongUidInbound.reads)

            assertEquals(false, attach.openCommand(CodeAttach.OPEN_COMMAND_CODE, slotUid, Inbound(null)))

            endpointCurrent = false
            val stalePinFd = PipeFd()
            assertEquals(false, attach.openCommand(CodeAttach.OPEN_COMMAND_CODE, slotUid, Inbound(stalePinFd)))
            assertEquals(1, stalePinFd.closes.get())
            endpointCurrent = true

            currentAssignment = assignment.copy(id = "assign2")
            val staleAssignmentFd = PipeFd()
            assertEquals(false, attach.openCommand(CodeAttach.OPEN_COMMAND_CODE, slotUid, Inbound(staleAssignmentFd)))
            assertEquals(1, staleAssignmentFd.closes.get())
            currentAssignment = assignment

            attach.close()
            val afterCloseFd = PipeFd()
            assertEquals(false, attach.openCommand(CodeAttach.OPEN_COMMAND_CODE, slotUid, Inbound(afterCloseFd)))
            assertEquals(1, afterCloseFd.closes.get())
        } finally {
            attach.close()
        }
    }

    @Test fun dispatchesFromTrustedContextAndTaintsAndCorrelatesAudit() {
        val attach = createAttach()
        try {
            val fd = PipeFd()
            assertEquals(true, attach.openCommand(CodeAttach.OPEN_COMMAND_CODE, slotUid, Inbound(fd)))
            fd.sendLine(CodeCommandHello(1, "cmd", listOf("probe"), cwd = "/work").toJson())
            val frames = fd.readFrames()
            assertEquals(
                listOf(
                    Frame(Frame.OUT, d = "conn1:call9:/data/user/0/app.receptor.sandbox.online1/files/home:/work\n"),
                    Frame(Frame.EXIT, c = Exit.OK),
                ),
                frames,
            )
            assertTrue(observedRisky)
            assertTrue(sessions.of(connection.id).tainted)
            assertEquals(listOf("probe:conn1:call9:0"), recorded)
        } finally {
            attach.close()
        }
    }

    @Test fun recognisesLocalPreflightsAndHonoursAgentPause() {
        val attach = createAttach()
        try {
            for (argv in listOf(listOf("--version"), listOf("job", "list"), listOf("files", "hash", "a"))) {
                val fd = PipeFd()
                assertEquals(true, attach.openCommand(CodeAttach.OPEN_COMMAND_CODE, slotUid, Inbound(fd)))
                fd.sendLine(CodeCommandHello(1, "cmd", argv).toJson())
                assertEquals(listOf(Frame(Frame.EXIT, c = Exit.OK)), fd.readFrames())
            }
            assertEquals(emptyList(), recorded)

            agentPaused = true
            val pausedFd = PipeFd()
            assertEquals(true, attach.openCommand(CodeAttach.OPEN_COMMAND_CODE, slotUid, Inbound(pausedFd)))
            pausedFd.sendLine(CodeCommandHello(1, "cmd", listOf("--version")).toJson())
            val frames = pausedFd.readFrames()
            assertEquals(Exit.UNAVAILABLE, frames.last().c)
            assertTrue(frames.first().d.orEmpty().contains("paused"))
        } finally {
            attach.close()
        }
    }

    @Test fun refusesAHelloThatNamesItsCallerOrIsTooLargeWithoutRunningCommands() {
        val attach = createAttach()
        try {
            val badLines = listOf(
                """{"v":1,"op":"cmd","argv":["probe"],"grant":"rc_forged"}""",
                """{"v":1,"op":"cmd","argv":["probe"],"home":"/evil"}""",
                """{"v":1,"op":"cmd","argv":["probe"],"call":"fake"}""",
                """{"v":1,"op":"cmd","argv":["probe"],"check_local":true}""",
                """{"v":1,"op":"cmd","argv":["${"x".repeat(CodeSandboxLimits.RUN_FRAME_MAX_BYTES)}"]}""",
            )
            for (line in badLines) {
                val fd = PipeFd()
                assertEquals(true, attach.openCommand(CodeAttach.OPEN_COMMAND_CODE, slotUid, Inbound(fd)))
                fd.sendLine(line)
                val frames = fd.readFrames()
                assertEquals(Exit.USAGE, frames.last().c, line.take(80))
            }
            assertEquals(emptyList(), recorded)
        } finally {
            attach.close()
        }
    }

    @Test fun pausesRunLifetimeDuringOwnerWaitsAndClosesWhenBudgetExpires() {
        val ended = CountDownLatch(1)
        val attach = createAttach(timeoutMs = 100L, holdPollMs = 10L) { ended.countDown() }
        try {
            held.set(true)
            nowMs.addAndGet(5_000L)
            Thread.sleep(60L)
            assertTrue(attach.isActive)
            assertEquals(100L, attach.budgetLeftMs)

            held.set(false)
            nowMs.addAndGet(150L)
            assertTrue(ended.await(2, TimeUnit.SECONDS))
            assertFalse(attach.isActive)
            val afterExpiry = PipeFd()
            assertEquals(false, attach.openCommand(CodeAttach.OPEN_COMMAND_CODE, slotUid, Inbound(afterExpiry)))
            assertEquals(1, afterExpiry.closes.get())
        } finally {
            attach.close()
        }
    }

    @Test fun aCommandOverTheLimitIsToldToRetryEvenFromAnotherRun() {
        val places = SocketPlaces(1)
        val waiting = PipeFd()
        createAttach(places = places).openCommand(CodeAttach.OPEN_COMMAND_CODE, slotUid, Inbound(waiting))

        val refused = PipeFd()
        assertEquals(true, createAttach(places = places).openCommand(CodeAttach.OPEN_COMMAND_CODE, slotUid, Inbound(refused)))
        assertEquals(Exit.RETRY_LATER, refused.readFrames().last().c)

        waiting.clientOut.close()
        val deadline = System.currentTimeMillis() + 5_000
        while (!places.tryTake(slotUid)) {
            assertTrue(System.currentTimeMillis() < deadline)
            Thread.sleep(10)
        }
    }

    @Test fun aCommandThatSendsNothingIsClosed() {
        val silent = PipeFd()
        createAttach(helloTimeoutMs = 50L).openCommand(CodeAttach.OPEN_COMMAND_CODE, slotUid, Inbound(silent))
        assertEquals(emptyList(), silent.readFrames())
        assertTrue(silent.closes.get() >= 1)
    }

    @Test fun closeImmediatelyClosesOpenCommandStreamsAndRunsOnEndOnce() {
        val ends = AtomicInteger(0)
        val attach = createAttach { ends.incrementAndGet() }
        val fd = PipeFd()
        assertEquals(true, attach.openCommand(CodeAttach.OPEN_COMMAND_CODE, slotUid, Inbound(fd)))
        fd.sendLine(CodeCommandHello(1, "cmd", listOf("hang")).toJson())
        assertTrue(commandStarted.await(5, TimeUnit.SECONDS))

        attach.close()
        attach.close()

        assertEquals(1, ends.get())
        assertTrue(fd.closes.get() >= 1)
        assertFalse(attach.isActive)
    }
}
