package app.receptor.broker

import app.receptor.broker.abilities.Abilities
import app.receptor.broker.commands.PhoneGuide
import app.receptor.broker.commands.Skill
import kotlinx.coroutines.runBlocking
import receptor.core.Exit
import receptor.core.cli.Caller
import receptor.core.cli.CommandRegistry
import receptor.core.cli.Io
import receptor.core.skills.Guide
import receptor.core.wire.ExecMode
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HelpTest {
    private val files = Guide.general.map { Guide.parse(it, File("src/main/assets", Guide.asset(it)).readBytes()) }

    @Test fun skillPrintsTheCurrentOverviewOrTheExactFile() = runBlocking<Unit> {
        var mode = ExecMode.RECEPTOR
        val registry = CommandRegistry({}, { null }).apply {
            add(Skill { PhoneGuide(files, mode, "Abilities available to you: none.") })
        }
        val output = StringBuilder()
        val io = object : Io by ScreenCommandRoutingTest.RecordingIo() {
            override suspend fun out(text: String) { output.append(text) }
            override suspend fun err(text: String) { output.append(text) }
        }
        suspend fun run(vararg words: String): Pair<Int, String> {
            output.clear()
            return registry.dispatch(listOf("skill", *words), Caller("connection", "Agent", ""), io) to output.toString()
        }
        val overview = run().second
        assertTrue("one Receptor command" in overview)
        assertFalse("screen" in overview || "pin" in overview)
        mode = ExecMode.SHELL
        assertTrue("fresh shell" in run().second)
        for (file in files) assertEquals(Exit.OK to file.text, run(file.topic))
        val refused = run("unknown")
        assertEquals(Exit.USAGE, refused.first)
        assertEquals(refused, run("screen"))
        assertEquals(refused, run("basics", "errors"))
        assertEquals(refused, run("../basics"))
    }

    @Test fun `the guide sends an agent to the request command instead of the owner's Settings`() {
        val basics = files.single { it.topic == "basics" }.text
        assertTrue("receptor perms request usage --why" in basics)
        assertTrue("instead of sending the owner to Settings" in basics)
        assertTrue("don't ask again for an hour" in basics)
    }

    @Test fun filesAreBoundedAndNamed() {
        assertFails { Guide.parse("basics", ByteArray(Guide.MAX_BYTES + 1)) }
        assertFails { Guide.parse("errors", files.first().text.toByteArray()) }
        assertFails { Guide.parse("basics", byteArrayOf(-1)) }
        assertFails { Guide.asset("../file") }
    }
}
