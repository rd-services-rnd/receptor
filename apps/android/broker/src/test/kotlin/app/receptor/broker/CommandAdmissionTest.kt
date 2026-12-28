package app.receptor.broker

import app.receptor.broker.agents.CallingAgent
import app.receptor.broker.commands.CommandAdmission
import app.receptor.broker.connection.SocketCommandStream
import app.receptor.broker.phone.LocalCommand
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import receptor.core.Clock
import receptor.core.Exit
import receptor.core.auth.CallGrants
import receptor.core.auth.Connection
import receptor.core.cli.Call
import receptor.core.cli.Command
import receptor.core.cli.CommandRegistry
import receptor.core.cli.Tier
import receptor.core.files.PathKind
import receptor.core.files.PathKindResult
import receptor.core.policy.AgentMode
import receptor.core.policy.AgentSettings
import receptor.core.policy.Policy
import receptor.core.policy.RiskyAbilityId
import receptor.core.policy.Sessions
import receptor.core.policy.Settings
import receptor.core.sandbox.SandboxAssignment
import receptor.core.sandbox.SandboxSlot
import receptor.core.testIds
import receptor.core.wire.CommandInput
import receptor.core.wire.Frame
import receptor.core.wire.GrantPresenter
import receptor.core.wire.Peer
import receptor.core.wire.PeerApp
import receptor.core.wire.PeerInstance
import receptor.core.wire.RuntimeInstance
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CommandAdmissionTest {
    private val clock = Clock { 10_000L }
    private val grants = CallGrants(clock, testIds())
    private val otherFront = PeerInstance(Peer(PeerApp.Front, 10_100), RuntimeInstance.parse("other1"))
    private val localFront = PeerInstance(Peer(PeerApp.Front, 10_200), RuntimeInstance.parse("local1"))
    private val sandboxPeer = Peer(PeerApp.Sandbox(SandboxSlot.ONLINE1), 10_300)
    private val sandboxInstance = PeerInstance(sandboxPeer, RuntimeInstance.parse("sandbox1"))
    private val connection = Connection("conn1", "client1", "Claude", "https://example.test/cb", "rg_conn1", 1_000L, 1_000L)

    private var liveConnection: Connection? = connection
    private var agentSettings: AgentSettings? = AgentMode.CAREFUL.settings
    private var sandboxAssignment: SandboxAssignment? = null
    private var agentPaused = false
    private var receptorPaused = false
    private val recordedCommands = mutableListOf<String>()
    private var observedRiskyContext = false

    private val policy = Policy(
        confirmer = { error("Test command must not ask") },
        sessions = Sessions(clock),
        settings = object : Settings {
            override fun findAgent(connectionId: String) = agentSettings
            override fun isAgentPaused(connectionId: String) = agentPaused
            override val ownerName = "Sam"
        },
        clock = clock,
    )

    private val commands = CommandRegistry({}, policy).apply {
        add(object : Command() {
            override val name = "echo"
            override val summary = "Echo"
            override val tier = Tier.METADATA

            override suspend fun run(call: Call): Int {
                observedRiskyContext = CallingAgent.canUseRiskyAbility(RiskyAbilityId.READ_CODES)
                val text = call.io.stdin().toString(Charsets.UTF_8)
                val kind = call.io.readPathKind("/home/note.txt")
                val written = call.io.writeFile("~/out.txt", "data:$text:$kind".toByteArray())
                call.out("${call.caller.connectionId}:${call.caller.callId}:$written")
                return Exit.OK
            }
        })
        add(object : Command() {
            override val name = "skill"
            override val summary = "Skill"
            override val tier = Tier.METADATA

            override suspend fun run(call: Call): Int {
                call.out("skill for ${call.caller.connectionId}")
                return Exit.OK
            }
        })
        add(LocalCommand("files hash", "<path>...", "SHA-256 of files"))
        add(LocalCommand("job list", "", "List background jobs"))
    }

    private val admission = CommandAdmission(
        callGrants = grants,
        findConnectionForGrant = { liveConnection?.takeIf { c -> c.grant == it } },
        findAgent = { if (it == connection.id) agentSettings else null },
        findSandbox = { if (it == connection.id) sandboxAssignment else null },
        isAgentPaused = { it == connection.id && agentPaused },
        getOwnerName = { "Sam" },
        isPaused = { receptorPaused },
        findAgentPauseRefusal = policy::findAgentPauseRefusal,
        getCommands = { commands },
        recordCommand = { call, exit, _ -> recordedCommands += "${call.command.name}:$exit" },
    )

    private fun issueFrontGrant(presenter: PeerInstance = otherFront): String =
        grants.create(connection.grant, presenter, GrantPresenter.Instance(presenter), lifetimeMs = 60_000L)

    private suspend fun run(
        argv: List<String>,
        grant: String,
        callId: String = "call1",
        presenter: PeerInstance = otherFront,
        checkLocal: Boolean = false,
        inbox: Channel<CommandInput> = Channel<CommandInput>().apply { close() },
    ): List<Frame> {
        val frames = mutableListOf<Frame>()
        SocketCommandStream.runWithInbox(inbox, { frames += it }, cwd = "/home", home = "/home", clock) { io ->
            admission.dispatch(argv, grant, callId, presenter, io, checkLocal)
        }
        return frames
    }

    @Test fun activeFrontGrantSendsExactSocketFramesAndRecordsCommand() = runBlocking {
        val grant = issueFrontGrant(otherFront)
        val inbox = Channel<CommandInput>(Channel.UNLIMITED)
        inbox.send(CommandInput.Data(Result.success("hi".toByteArray())))
        inbox.send(CommandInput.End)
        inbox.send(CommandInput.PathKindAnswer(Result.success(PathKind.FILE)))
        inbox.close()

        val frames = run(listOf("echo"), grant, callId = "c42", presenter = otherFront, inbox = inbox)

        assertEquals(
            listOf(
                Frame(Frame.ASK_STDIN),
                Frame(Frame.ASK_PATH_KIND, path = "/home/note.txt"),
                Frame(Frame.FILE_OPEN, path = "~/out.txt"),
                Frame(Frame.FILE_DATA, d = Base64.getEncoder().encodeToString("data:hi:${PathKindResult.Answered(PathKind.FILE)}".toByteArray())),
                Frame(Frame.FILE_CLOSE),
                Frame(Frame.OUT, d = "conn1:c42:/home/out.txt\n"),
                Frame(Frame.EXIT, c = Exit.OK),
            ),
            frames,
        )
        assertEquals(listOf("echo:0"), recordedCommands)
        assertFalse(observedRiskyContext)
    }

    @Test fun oneFrontsGrantIsNeverAdmittedFromAnother() = runBlocking {
        val localGrant = issueFrontGrant(localFront)
        val runtimeGrant = issueFrontGrant(otherFront)

        val localWithLocal = run(listOf("skill"), localGrant, presenter = localFront)
        assertEquals(listOf(Frame(Frame.OUT, d = "skill for conn1\n"), Frame(Frame.EXIT, c = Exit.OK)), localWithLocal)

        val localPresentedByRuntime = run(listOf("skill"), localGrant, presenter = otherFront)
        assertEquals(Exit.DENIED, localPresentedByRuntime.last().c)
        assertTrue(localPresentedByRuntime.first().d.orEmpty().contains("grant has ended"))

        val runtimePresentedByLocal = run(listOf("skill"), runtimeGrant, presenter = localFront)
        assertEquals(Exit.DENIED, runtimePresentedByLocal.last().c)
        assertTrue(runtimePresentedByLocal.first().d.orEmpty().contains("grant has ended"))
    }

    @Test fun refusalFramesMatchPausedEndedAndDisconnectedWording() = runBlocking {
        val ended = run(listOf("echo"), grant = "rc_gone")
        assertEquals(
            listOf(
                Frame(Frame.ERR, d = "receptor: this call's grant has ended.\nhint: Each exec call and trigger run has its own grant, which stops working when it ends.\n"),
                Frame(Frame.EXIT, c = Exit.DENIED),
            ),
            ended,
        )

        val activeGrant = issueFrontGrant()
        liveConnection = null
        val disconnected = run(listOf("echo"), grant = activeGrant)
        assertEquals(
            listOf(
                Frame(Frame.ERR, d = "receptor: this connection was disconnected on the phone.\nhint: Sign in again; Sam approves it on the phone.\n"),
                Frame(Frame.EXIT, c = Exit.DENIED),
            ),
            disconnected,
        )

        receptorPaused = true
        val paused = run(listOf("echo"), grant = "rc_gone")
        assertEquals(
            listOf(
                Frame(Frame.ERR, d = "receptor: paused: Sam paused Receptor on the phone.\nhint: Nothing will work until they resume it in the Receptor app.\n"),
                Frame(Frame.EXIT, c = Exit.UNAVAILABLE),
            ),
            paused,
        )
    }

    @Test fun openCommandsRunForADisconnectedAgentButRefuseAnEndedGrant() = runBlocking {
        val grant = issueFrontGrant()
        liveConnection = null
        for (argv in listOf(emptyList(), listOf("help"), listOf("--help"), listOf("-h"), listOf("skill"))) {
            val frames = run(argv, grant)
            assertEquals(Exit.OK, frames.last().c, argv.toString())
        }
        assertEquals(emptyList(), recordedCommands)

        val endedOpen = run(listOf("help"), grant = "rc_ended")
        assertEquals(Exit.DENIED, endedOpen.last().c)
        assertTrue(endedOpen.first().d.orEmpty().contains("grant has ended"))
    }

    @Test fun currencyCheckEnforcesCodeModeAndSandboxAssignmentAndSetsCallingAgent() = runBlocking {
        agentSettings = AgentMode.FULL_ACCESS.settings
        val frontGrant = issueFrontGrant()
        val frontRefusedForCodeMode = run(listOf("echo"), grant = frontGrant, presenter = otherFront)
        assertEquals(Exit.DENIED, frontRefusedForCodeMode.last().c)
        assertTrue(frontRefusedForCodeMode.first().d.orEmpty().contains("grant has ended"))

        val assignment = SandboxAssignment(SandboxSlot.ONLINE1, sandboxPeer.uid, "assign1")
        sandboxAssignment = assignment
        val sandboxGrant = grants.create(connection.grant, otherFront, GrantPresenter.AnyInstanceOf(sandboxPeer, assignment.id), lifetimeMs = 60_000L)
        val inbox = Channel<CommandInput>(Channel.UNLIMITED).apply {
            send(CommandInput.End)
            send(CommandInput.PathKindAnswer(Result.success(PathKind.MISSING)))
            close()
        }
        val admitted = run(listOf("echo"), grant = sandboxGrant, presenter = sandboxInstance, inbox = inbox)
        assertEquals(Exit.OK, admitted.last().c)
        assertTrue(observedRiskyContext)

        sandboxAssignment = assignment.copy(id = "assign2")
        val staleAssignment = run(listOf("echo"), grant = sandboxGrant, presenter = sandboxInstance)
        assertEquals(Exit.DENIED, staleAssignment.last().c)
        assertTrue(staleAssignment.first().d.orEmpty().contains("grant has ended"))
    }

    @Test fun checkLocalMatchesVersionAndLocalCommandsAndHonoursAgentPause() = runBlocking {
        val grant = issueFrontGrant()
        assertEquals(listOf(Frame(Frame.EXIT, c = Exit.OK)), run(listOf("--version"), grant, checkLocal = true))
        assertEquals(listOf(Frame(Frame.EXIT, c = Exit.OK)), run(listOf("files", "hash", "a"), grant, checkLocal = true))
        assertEquals(listOf(Frame(Frame.EXIT, c = Exit.OK)), run(listOf("job", "list"), grant, checkLocal = true))
        assertEquals(listOf(Frame(Frame.EXIT, c = Exit.DENIED)), run(listOf("echo"), grant, checkLocal = true))

        agentPaused = true
        val pausedLocal = run(listOf("--version"), grant, checkLocal = true)
        assertEquals(Exit.UNAVAILABLE, pausedLocal.last().c)
        assertTrue(pausedLocal.first().d.orEmpty().contains("paused"))
    }

    @Test fun `a connection ended by a socket read or write error is logged as an event, not a failure`() {
        val failures = mutableListOf<String>()
        val events = mutableListOf<String>()

        SocketCommandStream.recordConnectionEnd(java.io.IOException("Broken pipe"), failures::add, events::add)

        assertEquals(listOf("Connection ended by an I/O error"), events)
        assertEquals(emptyList(), failures)
    }

    @Test fun `a connection ended by any other exception is still logged as a failure`() {
        val failures = mutableListOf<String>()
        val events = mutableListOf<String>()

        SocketCommandStream.recordConnectionEnd(IllegalStateException("bug"), failures::add, events::add)

        assertEquals(listOf("Connection failed"), failures)
        assertEquals(emptyList(), events)
    }
}
