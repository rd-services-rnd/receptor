package app.receptor.broker.connection

import app.receptor.broker.BrokerApp
import app.receptor.broker.commands.BrokerCommands
import app.receptor.broker.commands.CommandAdmission
import app.receptor.broker.commands.InProcessCommands
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import receptor.core.Clock
import receptor.core.Exit
import receptor.core.auth.CallGrants
import receptor.core.auth.Connection
import receptor.core.cli.Call
import receptor.core.cli.Command
import receptor.core.cli.CommandRegistry
import receptor.core.cli.Tier
import receptor.core.features.Feature
import receptor.core.features.Features
import receptor.core.files.FrontHome
import receptor.core.mcp.CallEnvironment
import receptor.core.mcp.Principal
import receptor.core.policy.AgentMode
import receptor.core.policy.Policy
import receptor.core.policy.Sessions
import receptor.core.policy.Settings
import receptor.core.testIds
import receptor.core.wire.ExecMode
import receptor.core.wire.GrantPresenter
import receptor.core.wire.Peer
import receptor.core.wire.PeerApp
import receptor.core.wire.PeerInstance
import receptor.core.wire.RuntimeInstance
import receptor.server.mcp.ReceptorRun
import receptor.shell.ShellFolders
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class InProcessReceptorRunnerTest {
    private val base: File = Files.createTempDirectory("receptor-runner-adapter-test").toFile()
    private val connection = Connection("conn1", "client1", "Claude", "https://example.test/cb", "rg_conn1", 1_000L, 1_000L)
    private val principal = Principal(connection.id, connection.clientId, connection.name, connection.grant, ExecMode.RECEPTOR)
    private val frontHome = FrontHome.parse(connection.id)
    private val folders = ShellFolders(File(base, frontHome.home).apply { mkdirs() }, File(base, frontHome.tmp).apply { mkdirs() })
    private val clock = Clock(System::currentTimeMillis)
    private val grants = CallGrants(clock, testIds())
    private val localFront = PeerInstance(Peer(PeerApp.Front, 10_200), RuntimeInstance.parse("local1"))
    private val otherFront = PeerInstance(Peer(PeerApp.Front, 10_100), RuntimeInstance.parse("other1"))
    private val failures = mutableListOf<String>()

    private val policy = Policy(
        confirmer = { error("Test command must not ask") },
        sessions = Sessions(clock),
        settings = object : Settings {
            override fun findAgent(connectionId: String) = AgentMode.CAREFUL.settings
            override fun isAgentPaused(connectionId: String) = false
            override val ownerName = "Sam"
        },
        clock = clock,
    )

    private fun buildRunner(registry: CommandRegistry, holdPollMs: Long = 30L, tickMs: Long = 50L): InProcessReceptorRunner {
        val admission = CommandAdmission(
            callGrants = grants,
            findConnectionForGrant = { connection.takeIf { c -> c.grant == it } },
            findAgent = { if (it == connection.id) AgentMode.CAREFUL.settings else null },
            findSandbox = { null },
            isAgentPaused = { false },
            getOwnerName = { "Sam" },
            isPaused = { false },
            findAgentPauseRefusal = policy::findAgentPauseRefusal,
            getCommands = { registry },
            recordCommand = { _, _, _ -> },
        )
        return InProcessReceptorRunner(
            InProcessCommands(admission, clock, testIds(), failures::add, holdPollMs = holdPollMs, tickMs = tickMs),
            localFront,
        )
    }

    private fun issueGrant(presenter: PeerInstance = localFront): String =
        grants.create(connection.grant, presenter, GrantPresenter.Instance(presenter), lifetimeMs = 60_000L)

    @AfterTest fun deleteBase() {
        base.deleteRecursively()
    }

    @Test fun runsReceptorHelpUsingEnvironmentGrantAndCallId() = runBlocking {
        val registry = BrokerCommands.registry(BrokerApp(), { Features(Feature.entries.toSet()) }, policy)
        val runner = buildRunner(registry)
        val run = ReceptorRun(
            folders = folders,
            argv = listOf("help"),
            stdin = null,
            environment = CallEnvironment(issueGrant(), principal.clientName, "call-1"),
            principal = principal,
            timeoutMs = 5_000L,
        )

        val result = runner.run(run, onTick = {}, held = { false })

        assertEquals(Exit.OK, result.exitCode)
        assertTrue(result.output.contains("Use Receptor on this phone."), result.output)
        assertTrue(result.output.contains("Groups:"), result.output)
    }

    @Test fun forwardsStdinCallIdTicksHoldAndPresenter() = runBlocking {
        var seenCallId = ""
        val registry = CommandRegistry(failures::add, policy).apply {
            add(object : Command() {
                override val name = "echo"
                override val summary = "Echo stdin"
                override val tier = Tier.METADATA

                override suspend fun run(call: Call): Int {
                    seenCallId = call.caller.callId
                    val body = call.io.stdin().decodeToString()
                    delay(120L)
                    call.io.out("got:$body")
                    return Exit.OK
                }
            })
        }
        val runner = buildRunner(registry)
        val ticks = mutableListOf<Long>()
        var heldChecks = 0

        val ok = runner.run(
            ReceptorRun(folders, listOf("echo"), "hello", CallEnvironment(issueGrant(), "Claude", "call-42"), principal, 2_000L),
            onTick = { ticks += it },
            held = { heldChecks++; false },
        )
        assertEquals(Exit.OK, ok.exitCode)
        assertEquals("got:hello", ok.output)
        assertEquals("call-42", seenCallId)
        assertTrue(ticks.isNotEmpty())
        assertTrue(heldChecks > 0)

        val wrongPresenter = runner.run(
            ReceptorRun(folders, listOf("echo"), "hello", CallEnvironment(issueGrant(otherFront), "Claude", "call-43"), principal, 2_000L),
            onTick = {},
            held = { false },
        )
        assertEquals(Exit.DENIED, wrongPresenter.exitCode)
        assertTrue(wrongPresenter.output.contains("grant has ended"), wrongPresenter.output)
    }
}
