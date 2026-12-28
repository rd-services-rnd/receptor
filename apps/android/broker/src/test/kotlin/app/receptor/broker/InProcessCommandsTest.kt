package app.receptor.broker

import app.receptor.broker.commands.AuditList
import app.receptor.broker.commands.Batch
import app.receptor.broker.commands.BrokerCommands
import app.receptor.broker.commands.CommandAdmission
import app.receptor.broker.commands.InProcessCommands
import app.receptor.broker.phone.FilesShare
import app.receptor.broker.phone.LocalCommand
import app.receptor.broker.phone.UpdateCheck
import app.receptor.broker.remote.Links
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import receptor.core.Clip
import receptor.core.Clock
import receptor.core.Exit
import receptor.core.audit.AuditEntry
import receptor.core.auth.CallGrants
import receptor.core.auth.Connection
import receptor.core.cli.Call
import receptor.core.cli.Command
import receptor.core.cli.CommandRegistry
import receptor.core.cli.Tier
import receptor.core.features.Feature
import receptor.core.features.Features
import receptor.core.files.AppFolders
import receptor.core.files.FileLinkAddress
import receptor.core.files.FrontHome
import receptor.core.mcp.NoShell
import receptor.core.policy.AgentMode
import receptor.core.policy.Policy
import receptor.core.policy.Sessions
import receptor.core.policy.Settings
import receptor.core.testIds
import receptor.core.update.InstallSource
import receptor.core.wire.GrantPresenter
import receptor.core.wire.Peer
import receptor.core.wire.PeerApp
import receptor.core.wire.PeerInstance
import receptor.core.wire.RuntimeInstance
import receptor.core.wire.Wire
import receptor.shell.ShellFolders
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InProcessCommandsTest {
    private val base: File = Files.createTempDirectory("receptor-in-process-test").toFile()
    private val frontDataDir = File(base, "front-data").apply { mkdirs() }
    private val connection = Connection("conn1", "client1", "Claude", "https://example.test/cb", "rg_conn1", 1_000L, 1_000L)
    private val frontHome = FrontHome.parse(connection.id)
    private val folders = ShellFolders(File(frontDataDir, "files/${frontHome.home}").apply { mkdirs() }, File(frontDataDir, "files/${frontHome.tmp}").apply { mkdirs() })
    private val outside = File(base, "shared_prefs").apply { mkdirs() }

    private val clock = Clock(System::currentTimeMillis)
    private val grants = CallGrants(clock, testIds())
    private val localFront = PeerInstance(Peer(PeerApp.Front, 10_200), RuntimeInstance.parse("local1"))
    private val runtimeFront = PeerInstance(Peer(PeerApp.Front, 10_100), RuntimeInstance.parse("runtime1"))
    private val failures = mutableListOf<String>()

    private var agentSettings = AgentMode.CAREFUL.settings
    private var agentPaused = false
    private var receptorPaused = false
    private val auditEntries = listOf(
        AuditEntry(1, 1_760_000_000_000L, connection.id, "cmd", "status", "exit 0", AuditEntry.GENESIS, "h1"),
    )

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

    private lateinit var customRegistry: CommandRegistry

    private fun buildRunner(
        registry: CommandRegistry,
        outputLimitBytes: Int = Clip.DEFAULT_LIMIT,
        holdPollMs: Long = 50L,
        tickMs: Long = 100L,
    ): InProcessCommands {
        val admission = CommandAdmission(
            callGrants = grants,
            findConnectionForGrant = { connection.takeIf { c -> c.grant == it } },
            findAgent = { if (it == connection.id) agentSettings else null },
            findSandbox = { null },
            isAgentPaused = { it == connection.id && agentPaused },
            getOwnerName = { "Sam" },
            isPaused = { receptorPaused },
            findAgentPauseRefusal = policy::findAgentPauseRefusal,
            getCommands = { registry },
            recordCommand = { _, _, _ -> },
        )
        return InProcessCommands(admission, clock, testIds(), failures::add, outputLimitBytes, holdPollMs, tickMs)
    }

    private fun buildCustomRegistry(): CommandRegistry {
        val appFolders = AppFolders { pkg -> if (pkg == Wire.BROKER_PACKAGE) frontDataDir.absolutePath else null }
        val registry = CommandRegistry(failures::add, policy).apply {
            add(AuditList { _, _ -> auditEntries })
            add(UpdateCheck { InstallSource.RECEPTOR_SH })
            add(Batch({ customRegistry }, { _, _, _ -> }, { policy }))
            add(FilesShare(
                folders = appFolders,
                findOwnSandbox = { null },
                getAddress = { FileLinkAddress.Direct("https://mcp.receptor.sh") },
                createLink = { path, _, _, isOnce, connId, _, _ ->
                    Links.Link("tok12345", receptor.core.files.LinkKind.Known.SHARE, path, null, 1_760_003_600_000L, isOnce, false, 0L, connId, 1_760_000_000_000L)
                },
            ))
            add(LocalCommand("files hash", "<path>...", "SHA-256 of files"))
            add(LocalCommand("job list", "", "List background jobs"))
            add(object : Command() {
                override val name = "spill"
                override val summary = "Emit large output"
                override val tier = Tier.METADATA

                override suspend fun run(call: Call): Int {
                    call.io.out("A".repeat(Clip.DEFAULT_LIMIT) + "Z".repeat(512))
                    return Exit.OK
                }
            })
            add(object : Command() {
                override val name = "slow"
                override val summary = "Sleep until cancelled"
                override val tier = Tier.METADATA

                override suspend fun run(call: Call): Int {
                    call.io.out("started\n")
                    delay(60_000L)
                    return Exit.OK
                }
            })
        }
        customRegistry = registry
        return registry
    }

    private fun issueGrant(presenter: PeerInstance = localFront): String =
        grants.create(connection.grant, presenter, GrantPresenter.Instance(presenter), lifetimeMs = 60_000L)

    @AfterTest fun deleteBase() {
        base.deleteRecursively()
    }

    @Test fun receptorHelpRunsThroughBrokerCommandsRegistry() = runBlocking {
        val registry = BrokerCommands.registry(BrokerApp(), { Features(Feature.entries.toSet()) }, policy)
        val runner = buildRunner(registry)
        val grant = issueGrant()

        val result = runner.run(folders, listOf("help"), grant = grant, callId = "c1", presenter = localFront, timeoutMs = 5_000L)

        assertEquals(Exit.OK, result.exitCode)
        assertFalse(result.truncated)
        assertNull(result.outputPath)
        assertFalse(result.timedOut)
        assertTrue(result.output.contains("Use Receptor on this phone."), result.output)
        assertTrue(result.output.contains("Groups:"), result.output)
    }

    @Test fun auditListWritesFileIntoHomeViaTildeAndRelativePaths() = runBlocking {
        val runner = buildRunner(buildCustomRegistry())
        val grant = issueGrant()

        val tildeResult = runner.run(
            folders,
            listOf("audit", "list", "--json", "--out", "~/reports/audit.jsonl"),
            grant = grant,
            callId = "c2",
            presenter = localFront,
            timeoutMs = 5_000L,
        )
        assertEquals(Exit.OK, tildeResult.exitCode, tildeResult.output)
        val writtenTilde = File(folders.home, "reports/audit.jsonl")
        assertTrue(writtenTilde.exists())
        assertTrue(writtenTilde.readText().contains("\"action\":\"cmd\""), writtenTilde.readText())
        assertTrue(tildeResult.output.contains("written to ${writtenTilde.path}"), tildeResult.output)

        val relResult = runner.run(
            folders,
            listOf("audit", "list", "--json", "--out", "nested/rel.jsonl"),
            grant = grant,
            callId = "c3",
            presenter = localFront,
            timeoutMs = 5_000L,
        )
        assertEquals(Exit.OK, relResult.exitCode, relResult.output)
        val writtenRel = File(folders.home, "nested/rel.jsonl")
        assertTrue(writtenRel.exists())
        assertEquals(writtenTilde.readText(), writtenRel.readText())
    }

    @Test fun writeFileOutsideRootsIsRefusedWithCliTextAndExitCode() = runBlocking {
        val runner = buildRunner(buildCustomRegistry())
        val grant = issueGrant()
        val secretTarget = File(outside, "runtime.xml")
        Files.createSymbolicLink(File(folders.home, "prefs").toPath(), outside.toPath())

        for (badPath in listOf(secretTarget.absolutePath, "~/prefs/runtime.xml", "../shared_prefs/runtime.xml")) {
            val result = runner.run(
                folders,
                listOf("audit", "list", "--json", "--out", badPath),
                grant = grant,
                callId = "c4",
                presenter = localFront,
                timeoutMs = 5_000L,
            )
            assertEquals(Exit.DENIED, result.exitCode, badPath)
            assertEquals("$badPath is outside your home, your tmp folder and shared storage\n", result.output)
            assertFalse(secretTarget.exists(), badPath)
        }
    }

    @Test fun stdinIsPassedThroughToBatchEndToEnd() = runBlocking {
        val runner = buildRunner(buildCustomRegistry())
        val grant = issueGrant()

        val result = runner.run(
            folders,
            listOf("batch"),
            stdin = "update check\naudit list --json\n",
            grant = grant,
            callId = "c5",
            presenter = localFront,
            timeoutMs = 5_000L,
        )

        assertEquals(Exit.OK, result.exitCode, result.output)
        assertTrue(result.output.contains("1 ok"), result.output)
        assertTrue(result.output.contains("2 ok"), result.output)
        assertTrue(result.output.contains("\"action\":\"cmd\""), result.output)
    }

    @Test fun endedPausedAndWrongPresenterGrantsAreRefused() = runBlocking {
        val registry = BrokerCommands.registry(BrokerApp(), { Features(Feature.entries.toSet()) }, policy)
        val runner = buildRunner(registry)

        val ended = runner.run(folders, listOf("status"), grant = "rc_ended", callId = "c7", presenter = localFront, timeoutMs = 5_000L)
        assertEquals(Exit.DENIED, ended.exitCode)
        assertEquals(
            "receptor: this call's grant has ended.\nhint: Each exec call and trigger run has its own grant, which stops working when it ends.\n",
            ended.output,
        )

        val runtimeGrant = issueGrant(runtimeFront)
        val crossPresenter = runner.run(folders, listOf("status"), grant = runtimeGrant, callId = "c8", presenter = localFront, timeoutMs = 5_000L)
        assertEquals(Exit.DENIED, crossPresenter.exitCode)
        assertTrue(crossPresenter.output.contains("grant has ended"), crossPresenter.output)

        receptorPaused = true
        val paused = runner.run(folders, listOf("status"), grant = "rc_ended", callId = "c9", presenter = localFront, timeoutMs = 5_000L)
        assertEquals(Exit.UNAVAILABLE, paused.exitCode)
        assertEquals(
            "receptor: paused: Sam paused Receptor on the phone.\nhint: Nothing will work until they resume it in the Receptor app.\n",
            paused.output,
        )
    }

    @Test fun outputOverCapSpillsToLogFileWithTruncatedFlag() = runBlocking {
        val runner = buildRunner(buildCustomRegistry())
        val grant = issueGrant()

        val result = runner.run(folders, listOf("spill"), grant = grant, callId = "c10", presenter = localFront, timeoutMs = 5_000L)

        assertEquals(Exit.OK, result.exitCode)
        assertTrue(result.truncated)
        val logPath = assertNotNull(result.outputPath)
        val logFile = File(logPath)
        assertTrue(logFile.exists())
        assertEquals(folders.logDir.canonicalFile, logFile.parentFile?.canonicalFile)
        assertEquals("A".repeat(Clip.DEFAULT_LIMIT) + "Z".repeat(512), logFile.readText())
        assertTrue(result.output.contains("bytes cut; full output in output_path"), result.output)
    }

    @Test fun slowCommandTimesOutFiresTicksAndHonoursHold() = runBlocking {
        val runner = buildRunner(buildCustomRegistry(), holdPollMs = 40L, tickMs = 80L)
        val grant = issueGrant()
        val ticks = mutableListOf<Long>()
        var holdChecks = 0

        val result = runner.run(
            folders,
            listOf("slow"),
            grant = grant,
            callId = "c11",
            presenter = localFront,
            timeoutMs = 150L,
            onTick = { ticks += it },
            held = {
                holdChecks++
                holdChecks <= 2
            },
        )

        assertEquals(Exit.TIMEOUT, result.exitCode)
        assertTrue(result.timedOut)
        assertEquals("started\n", result.output)
        assertTrue(ticks.isNotEmpty())
        assertTrue(holdChecks >= 3)
    }

    @Test fun localVersionFilesHashAndJobRefusalsMatchCliAndNoShell() = runBlocking {
        val runner = buildRunner(buildCustomRegistry())
        val grant = issueGrant()

        val version = runner.run(folders, listOf("--version"), grant = grant, callId = "c12", presenter = localFront, timeoutMs = 5_000L)
        assertEquals(Exit.OK, version.exitCode)
        assertEquals("receptor cli 1\n", version.output)

        val sample = File(folders.home, "sample.txt").apply { writeText("abc") }
        val secret = File(outside, "secret.txt").apply { writeText("abc") }
        val hashOk = runner.run(folders, listOf("files", "hash", "sample.txt", "~/sample.txt", sample.absolutePath), grant = grant, callId = "c13", presenter = localFront, timeoutMs = 5_000L)
        assertEquals(Exit.OK, hashOk.exitCode, hashOk.output)
        val expectedHex = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        assertEquals(
            "$expectedHex  sample.txt\n$expectedHex  ~/sample.txt\n$expectedHex  ${sample.absolutePath}\n",
            hashOk.output,
        )

        val hashOutside = runner.run(folders, listOf("files", "hash", secret.absolutePath), grant = grant, callId = "c14", presenter = localFront, timeoutMs = 5_000L)
        assertEquals(Exit.DENIED, hashOutside.exitCode)
        assertEquals("receptor files hash: ${secret.absolutePath} is outside your home, your tmp folder and shared storage\n", hashOutside.output)

        val hashUsage = runner.run(folders, listOf("files", "hash"), grant = grant, callId = "c15", presenter = localFront, timeoutMs = 5_000L)
        assertEquals(Exit.USAGE, hashUsage.exitCode)
        assertEquals("receptor files hash: give one or more files\n", hashUsage.output)

        for (jobArgv in listOf(listOf("job", "list"), listOf("job", "wait", "j1"), listOf("job"))) {
            val refused = runner.run(folders, jobArgv, grant = grant, callId = "c16", presenter = localFront, timeoutMs = 5_000L)
            assertEquals(Exit.DENIED, refused.exitCode, jobArgv.toString())
            assertEquals(NoShell.buildRefusalText(NoShell.JOB), refused.output, jobArgv.toString())
        }

        agentPaused = true
        val pausedVersion = runner.run(folders, listOf("--version"), grant = grant, callId = "c17", presenter = localFront, timeoutMs = 5_000L)
        assertEquals(Exit.UNAVAILABLE, pausedVersion.exitCode)
        assertTrue(pausedVersion.output.contains("paused"), pausedVersion.output)
    }

    @Test fun readPathKindWorksThroughFilesShare() = runBlocking {
        agentSettings = AgentMode.CAREFUL.settings.copy(asking = emptySet())
        val runner = buildRunner(buildCustomRegistry())
        val grant = issueGrant()
        val sample = File(folders.home, "note.txt").apply { writeText("hello") }

        val shared = runner.run(folders, listOf("files", "share", sample.absolutePath), grant = grant, callId = "c18", presenter = localFront, timeoutMs = 5_000L)
        assertEquals(Exit.OK, shared.exitCode, shared.output)
        assertTrue(shared.output.contains("https://mcp.receptor.sh/f/tok12345/note.txt"), shared.output)

        val missing = runner.run(folders, listOf("files", "share", File(folders.home, "missing.txt").absolutePath), grant = grant, callId = "c19", presenter = localFront, timeoutMs = 5_000L)
        assertEquals(Exit.FAILED, missing.exitCode)
        assertTrue(missing.output.contains("not-found"), missing.output)
    }
}
