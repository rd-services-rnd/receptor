package app.receptor.broker

import app.receptor.broker.commands.CommandAdmission
import app.receptor.broker.phone.LocalCommand
import app.receptor.broker.sandbox.AttachedCommandStream
import app.receptor.broker.sandbox.CodeAttachInbound
import app.receptor.broker.sandbox.CodeRunAttach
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
import receptor.core.files.PathKind
import receptor.core.files.PathKindResult
import receptor.core.policy.AgentMode
import receptor.core.policy.AgentSettings
import receptor.core.policy.Policy
import receptor.core.policy.Sessions
import receptor.core.policy.Settings
import receptor.core.sandbox.SandboxAssignment
import receptor.core.sandbox.SandboxSlot
import receptor.core.testIds
import receptor.core.wire.CodeAttach
import java.io.File
import java.net.ProtocolFamily
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.channels.Channels
import java.nio.channels.ServerSocketChannel
import java.nio.channels.SocketChannel
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CodeCommandEndToEndTest {
    private val root: File = Files.createTempDirectory("receptor-code-e2e").toFile()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val clock = Clock { 20_000L }
    private val sessions = Sessions(clock)
    private val failures = mutableListOf<String>()
    private val recorded = mutableListOf<String>()
    private val slowStarted = CountDownLatch(1)

    private val conn1 = Connection("conn1", "c1", "Claude", "https://example.test/1", "rg_1", 1_000L, 1_000L)
    private val conn2 = Connection("conn2", "c2", "Codex", "https://example.test/2", "rg_2", 1_000L, 1_000L)
    private val slot1 = SandboxAssignment(SandboxSlot.ONLINE1, 10_301, "assign1")
    private val slot2 = SandboxAssignment(SandboxSlot.OFFLINE1, 10_302, "assign2")
    private val home1 = File(root, "home1").apply { mkdirs() }
    private val home2 = File(root, "home2").apply { mkdirs() }

    private val connections = mutableMapOf(conn1.grant to conn1, conn2.grant to conn2)
    private val agents = mutableMapOf<String, AgentSettings>(conn1.id to AgentMode.FULL_ACCESS.settings, conn2.id to AgentMode.TRUSTED.settings)
    private val assignments = mutableMapOf(conn1.id to slot1, conn2.id to slot2)
    private val pausedAgents = mutableSetOf<String>()
    private var receptorPaused = false

    private val policy = Policy(
        confirmer = { error("Test command must not ask") },
        sessions = sessions,
        settings = object : Settings {
            override fun findAgent(connectionId: String) = agents[connectionId]
            override fun isAgentPaused(connectionId: String) = connectionId in pausedAgents
            override val ownerName = "Sam"
        },
        clock = clock,
    )

    private val commands = CommandRegistry(failures::add, policy).apply {
        add(object : Command() {
            override val name = "echo"
            override val summary = "Echo"
            override val tier = Tier.METADATA

            override suspend fun run(call: Call): Int {
                call.out("${call.caller.connectionId}:${call.caller.callId}:${call.io.home}:${call.rawArgs.joinToString(",")}")
                return Exit.OK
            }
        })
        add(object : Command() {
            override val name = "pipe"
            override val summary = "Pipe"
            override val tier = Tier.METADATA

            override suspend fun run(call: Call): Int {
                val input = call.io.stdin().toString(Charsets.UTF_8)
                val target = call.rawArgs.first()
                val kind = call.io.readPathKind(target)
                val written = call.io.writeFile("~/saved/out.txt", "in=$input;kind=$kind".toByteArray())
                call.out(written)
                return Exit.OK
            }
        })
        add(object : Command() {
            override val name = "block"
            override val summary = "Block"
            override val tier = Tier.METADATA

            override suspend fun run(call: Call): Int {
                slowStarted.countDown()
                call.io.stdin()
                return Exit.OK
            }
        })
        add(LocalCommand("files hash", "<path>...", "SHA-256 of files"))
        add(LocalCommand("job list", "", "List background jobs"))
    }

    private val admission = CommandAdmission(
        callGrants = CallGrants(clock, testIds()),
        findConnectionForGrant = { connections[it] },
        findAgent = { agents[it] },
        findSandbox = { assignments[it] },
        isAgentPaused = { it in pausedAgents },
        getOwnerName = { "Sam" },
        isPaused = { receptorPaused },
        findAgentPauseRefusal = policy::findAgentPauseRefusal,
        getCommands = { commands },
        recordCommand = { call, exit, _ -> synchronized(recorded) { recorded += "${call.command.name}:${call.caller.connectionId}:${call.caller.callId}:$exit" } },
    )

    private class SocketEndpoint(
        val socketFile: File,
        val attach: CodeRunAttach<SocketChannel>,
        private val slotUid: Int,
    ) : AutoCloseable {
        private val server = (ServerSocketChannel::class.java
            .getMethod("open", ProtocolFamily::class.java)
            .invoke(null, StandardProtocolFamily.UNIX) as ServerSocketChannel).apply {
            bind(UnixDomainSocketAddress.of(socketFile.toPath()))
        }
        private val acceptThread = thread(isDaemon = true, name = "test-code-unix") {
            while (true) {
                val accepted = try {
                    server.accept()
                } catch (_: Exception) {
                    break
                }
                val ok = attach.openCommand(
                    CodeAttach.OPEN_COMMAND_CODE,
                    slotUid,
                    object : CodeAttachInbound<SocketChannel> {
                        override fun enforceInterface() = Unit
                        override fun readFileDescriptor(): SocketChannel = accepted
                    },
                )
                if (ok != true) runCatching { accepted.close() }
            }
        }

        override fun close() {
            attach.close()
            runCatching { server.close() }
            acceptThread.join(1_000)
        }
    }

    private fun openEndpoint(
        name: String,
        connection: Connection,
        assignment: SandboxAssignment,
        home: File,
        callId: String,
    ): SocketEndpoint {
        val attach = CodeRunAttach<SocketChannel>(
            parentScope = scope,
            admission = admission,
            clock = clock,
            connectionId = connection.id,
            connectionGrant = connection.grant,
            callId = callId,
            assignment = assignment,
            approvedSlotUid = assignment.uid,
            isEndpointCurrent = { true },
            isAssignmentCurrent = { assignments[connection.id] == assignment },
            slotHome = home.absolutePath,
            timeoutMs = 30_000L,
            isHeld = { false },
            openStream = { ch ->
                AttachedCommandStream(
                    input = Channels.newInputStream(ch),
                    output = Channels.newOutputStream(ch),
                    wakeAndClose = {
                        runCatching { ch.shutdownInput() }
                        runCatching { ch.shutdownOutput() }
                        runCatching { ch.close() }
                    },
                )
            },
            recordFailure = { synchronized(failures) { failures += it } },
            recordEvent = {},
        )
        return SocketEndpoint(File(root, "$name.sock"), attach, assignment.uid)
    }

    private data class CliResult(val exitCode: Int, val stdout: String, val stderr: String)

    private fun runCli(
        socketFile: File,
        home: File,
        args: List<String>,
        stdin: String = "",
    ): CliResult {
        val process = ProcessBuilder(listOf(cliBinary.absolutePath) + args)
            .directory(home)
            .apply {
                val env = environment()
                env.clear()
                env["HOME"] = home.absolutePath
                env["RECEPTOR_SOCKET"] = socketFile.absolutePath
            }
            .start()
        process.outputStream.use { it.write(stdin.toByteArray(Charsets.UTF_8)) }
        val stdout = process.inputStream.readBytes().toString(Charsets.UTF_8)
        val stderr = process.errorStream.readBytes().toString(Charsets.UTF_8)
        assertTrue(process.waitFor(10, TimeUnit.SECONDS))
        return CliResult(process.exitValue(), stdout, stderr)
    }

    @AfterTest fun tearDown() {
        scope.cancel()
        root.deleteRecursively()
    }

    @Test fun realCliExecutesCommandsStdinFilesPathKindsAndLocalPreflights() {
        val existingFile = File(home1, "note.txt").apply { writeText("hello") }
        val folder = File(home1, "sub").apply { mkdirs() }
        openEndpoint("run1", conn1, slot1, home1, "call1").use { endpoint ->
            val echo = runCli(endpoint.socketFile, home1, listOf("echo", "one", "two"))
            assertEquals(Exit.OK, echo.exitCode, echo.stderr)
            assertEquals("conn1:call1:${home1.absolutePath}:one,two\n", echo.stdout)

            val piped = runCli(endpoint.socketFile, home1, listOf("pipe", existingFile.absolutePath), stdin = "body-data")
            assertEquals(Exit.OK, piped.exitCode, piped.stderr)
            assertEquals(File(home1, "saved/out.txt").absolutePath + "\n", piped.stdout)
            assertEquals("in=body-data;kind=${PathKindResult.Answered(PathKind.FILE)}", File(home1, "saved/out.txt").readText())

            val folderKind = runCli(endpoint.socketFile, home1, listOf("pipe", folder.absolutePath), stdin = "dir")
            assertEquals(Exit.OK, folderKind.exitCode, folderKind.stderr)
            assertEquals("in=dir;kind=${PathKindResult.Answered(PathKind.FOLDER)}", File(home1, "saved/out.txt").readText())

            val missingKind = runCli(endpoint.socketFile, home1, listOf("pipe", File(home1, "absent").absolutePath), stdin = "none")
            assertEquals(Exit.OK, missingKind.exitCode, missingKind.stderr)
            assertEquals("in=none;kind=${PathKindResult.Answered(PathKind.MISSING)}", File(home1, "saved/out.txt").readText())

            val version = runCli(endpoint.socketFile, home1, listOf("--version"))
            assertEquals(Exit.OK, version.exitCode, version.stderr)
            assertEquals("receptor cli 1\n", version.stdout)

            val jobs = runCli(endpoint.socketFile, home1, listOf("job", "list"))
            assertEquals(Exit.OK, jobs.exitCode, jobs.stderr)
            assertEquals("(no jobs)\n", jobs.stdout)

            val hashed = runCli(endpoint.socketFile, home1, listOf("files", "hash", existingFile.absolutePath))
            assertEquals(Exit.OK, hashed.exitCode, hashed.stderr)
            assertTrue(hashed.stdout.contains("2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824"))
        }
    }

    @Test fun simultaneousRunsStayIsolatedAndForgedHelloFieldsAreRefused() {
        openEndpoint("runA", conn1, slot1, home1, "callA").use { epA ->
            openEndpoint("runB", conn2, slot2, home2, "callB").use { epB ->
                val resA = runCli(epA.socketFile, home1, listOf("echo", "fromA"))
                val resB = runCli(epB.socketFile, home2, listOf("echo", "fromB"))
                assertEquals("conn1:callA:${home1.absolutePath}:fromA\n", resA.stdout)
                assertEquals("conn2:callB:${home2.absolutePath}:fromB\n", resB.stdout)

                for (forged in listOf(
                    """{"v":1,"op":"cmd","argv":["echo"],"grant":"rg_2"}""",
                    """{"v":1,"op":"cmd","argv":["echo"],"home":"/other"}""",
                    """{"v":1,"op":"cmd","argv":["echo"],"call":"other"}""",
                    """{"v":1,"op":"cmd","argv":["echo"],"check_local":true}""",
                )) {
                    SocketChannel.open(UnixDomainSocketAddress.of(epA.socketFile.toPath())).use { ch ->
                        val out = Channels.newOutputStream(ch)
                        out.write((forged + "\n").toByteArray(Charsets.UTF_8))
                        out.flush()
                        val reply = Channels.newInputStream(ch).bufferedReader().readLines()
                        assertTrue(reply.any { it.contains("\"c\":2") }, reply.toString())
                    }
                }
            }
        }
    }

    @Test fun ownerPauseAndRunEndStopCliCallsImmediately() {
        openEndpoint("runPause", conn1, slot1, home1, "callP").use { endpoint ->
            pausedAgents += conn1.id
            val pausedLocal = runCli(endpoint.socketFile, home1, listOf("--version"))
            assertEquals(Exit.UNAVAILABLE, pausedLocal.exitCode)
            assertTrue(pausedLocal.stderr.contains("paused"))
            pausedAgents -= conn1.id

            receptorPaused = true
            val globalPause = runCli(endpoint.socketFile, home1, listOf("echo", "nope"))
            assertEquals(Exit.UNAVAILABLE, globalPause.exitCode)
            assertTrue(globalPause.stderr.contains("paused"))
            receptorPaused = false

            val blocked = ProcessBuilder(cliBinary.absolutePath, "block")
                .directory(home1)
                .apply {
                    environment().clear()
                    environment()["HOME"] = home1.absolutePath
                    environment()["RECEPTOR_SOCKET"] = endpoint.socketFile.absolutePath
                }
                .start()
            assertTrue(slowStarted.await(5, TimeUnit.SECONDS))
            endpoint.attach.close()
            assertTrue(blocked.waitFor(5, TimeUnit.SECONDS))
            assertFalse(blocked.exitValue() == Exit.OK)

            val afterEnd = runCli(endpoint.socketFile, home1, listOf("echo", "late"))
            assertEquals(Exit.UNAVAILABLE, afterEnd.exitCode)
        }
    }

    private companion object {
        val cliBinary: File by lazy {
            val out = Files.createTempDirectory("receptor-cli-bin").resolve("receptor").toFile()
            checkNotNull(out.parentFile).deleteOnExit()
            out.deleteOnExit()
            val cliDir = File(checkNotNull(System.getProperty("user.dir"))).resolve("../cli").canonicalFile
            val process = ProcessBuilder("go", "build", "-o", out.absolutePath, ".")
                .directory(cliDir)
                .redirectErrorStream(true)
                .start()
            val log = process.inputStream.readBytes().toString(Charsets.UTF_8)
            check(process.waitFor(60, TimeUnit.SECONDS) && process.exitValue() == 0) {
                "failed to build receptor CLI for test: $log"
            }
            out
        }
    }
}
