package app.receptor.broker

import app.receptor.broker.phone.BuildInfo
import app.receptor.broker.phone.UpdateCheck
import app.receptor.broker.phone.UpdateInstall
import app.receptor.broker.phone.UpdateStatus
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.Clock
import receptor.core.Exit
import receptor.core.cli.Caller
import receptor.core.cli.Command
import receptor.core.cli.CommandRegistry
import receptor.core.cli.Gate
import receptor.core.cli.Io
import receptor.core.cli.Reason
import receptor.core.cli.StdinLimit
import receptor.core.files.PathKindResult
import receptor.core.update.InstallSource
import receptor.core.update.ManualUpdate
import java.io.OutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class UpdateCommandsTest {
    private val caller = Caller("c1", "Claude", "grant")

    private class RecordingIo : Io {
        val stdout = StringBuilder()
        val stderr = StringBuilder()
        override val clock = Clock { 0 }
        override val cwd: String? = null
        override val home: String? = null
        override suspend fun out(text: String) { stdout.append(text) }
        override suspend fun err(text: String) { stderr.append(text) }
        override suspend fun stdin(): ByteArray = error("must not read stdin")
        override suspend fun copyStdin(to: OutputStream, limit: StdinLimit): Long = error("must not copy stdin")
        override suspend fun writeFile(path: String, data: ByteArray): String = error("Unexpected file")
        override suspend fun readPathKind(path: String): PathKindResult = error("Unexpected path check")
    }

    private fun dispatch(command: Command, argv: List<String>, gate: Gate = Gate { null }): Triple<Int, String, String> = runBlocking {
        val io = RecordingIo()
        val registry = CommandRegistry({}, gate).apply { add(command) }
        val exit = registry.dispatch(command.name.split(' ') + argv, caller, io)
        Triple(exit, io.stdout.toString(), io.stderr.toString())
    }

    @Test fun `update status emits only the four installed-version keys`() {
        val installed = mapOf(
            "app.receptor.broker" to BuildInfo("0.3.100", 100L, "abc1234", "main", "2026-12-13"),
            BrokerApp.FRONT_SHELL_PACKAGE to BuildInfo("0.3.100", 100L, "abc1234", "main", "2026-12-13"),
        )
        val (exit, stdout, stderr) = dispatch(UpdateStatus(installed::get) { "app.receptor.broker" }, listOf("--json"))
        assertEquals(Exit.OK, exit)
        assertEquals("", stderr)
        val obj = Json.parseToJsonElement(stdout.trim()).jsonObject
        assertEquals(setOf("receptor", "shell", "commit", "branch"), obj.keys)
        assertEquals("0.3.100 (100)", obj.getValue("receptor").jsonPrimitive.content)
        assertEquals("0.3.100 (100)", obj.getValue("shell").jsonPrimitive.content)
        assertEquals("abc1234", obj.getValue("commit").jsonPrimitive.content)
        assertEquals("main", obj.getValue("branch").jsonPrimitive.content)
    }

    @Test fun `update status reports a missing Receptor Code without feed keys`() {
        val installed = mapOf(
            "app.receptor.broker" to BuildInfo("0.3.100", 100L, "abc1234", "main", "2026-12-13"),
        )
        val (exit, stdout, _) = dispatch(UpdateStatus(installed::get) { "app.receptor.broker" }, listOf("--json"))
        assertEquals(Exit.OK, exit)
        val obj = Json.parseToJsonElement(stdout.trim()).jsonObject
        assertEquals(setOf("receptor", "shell", "commit", "branch"), obj.keys)
        assertEquals("not installed", obj.getValue("shell").jsonPrimitive.content)
    }

    @Test fun `update check tells the agent how the owner updates Receptor`() {
        val (exit, stdout, stderr) = dispatch(UpdateCheck { InstallSource.RECEPTOR_SH }, emptyList())
        assertEquals(Exit.OK, exit)
        assertEquals("", stderr)
        assertEquals("${InstallSource.RECEPTOR_SH.checkLine}\n", stdout)
    }

    @Test fun `update install refuses at once with never before reading stdin or asking the owner`() {
        var gateAsked = false
        val gate = Gate { gateAsked = true; null }
        val (exit, stdout, stderr) = dispatch(
            UpdateInstall { InstallSource.RECEPTOR_SH },
            listOf("--file", "/tmp/receptor.apk", "--from-stdin", "--json"),
            gate,
        )
        assertEquals(Exit.DENIED, exit)
        assertEquals("", stdout)
        assertEquals(false, gateAsked)
        val obj = Json.parseToJsonElement(stderr.trim()).jsonObject
        assertEquals(Reason.NEVER.key, obj.getValue("error").jsonPrimitive.content)
        assertEquals(ManualUpdate.INSTALL_REFUSED, obj.getValue("message").jsonPrimitive.content)
        assertEquals(InstallSource.RECEPTOR_SH.hint, obj.getValue("hint").jsonPrimitive.content)
        assertEquals(Exit.DENIED, obj.getValue("exit").jsonPrimitive.int)
    }

    @Test fun `update install keeps its usage errors for missing flags`() {
        val (noFileExit, _, noFileErr) = dispatch(UpdateInstall { InstallSource.RECEPTOR_SH }, listOf("--from-stdin"))
        assertEquals(Exit.USAGE, noFileExit)
        assertTrue("--file is required" in noFileErr)

        val (noStdinExit, _, noStdinErr) = dispatch(UpdateInstall { InstallSource.RECEPTOR_SH }, listOf("--file", "/tmp/receptor.apk"))
        assertEquals(Exit.USAGE, noStdinExit)
        assertTrue("run it through the receptor command" in noStdinErr)
    }
}
