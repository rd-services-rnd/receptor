package receptor.core.cli

import kotlinx.coroutines.test.runTest
import receptor.core.Exit
import kotlin.test.Test
import kotlin.test.assertEquals

class FileLinkDispatchTest {
    @Test fun dispatchResolvesTheCallerPathOnceForPolicyAndExecution() = runTest {
        var directoryReads = 0
        val output = FakeIo()
        val io = object : Io by output {
            override val cwd: String get() { directoryReads++; return "/work/sub" }
            override val home = "/home/test"
        }
        val command = object : Command() {
            override val name = "files share"
            override val summary = ""
            override val tier = Tier.READ
            override val arguments = ArgumentParser(FileLinkInput::parseShare)
            override suspend fun run(call: Call): Int {
                call.out(call.arguments(arguments).path.getOrThrow().value)
                return Exit.OK
            }
        }
        val registry = CommandRegistry({ error(it) }) { call ->
            assertEquals("/work/file", call.arguments(command.arguments).path.getOrThrow().value)
            null
        }.apply { add(command) }
        assertEquals(Exit.OK, registry.dispatch(listOf("files", "share", "../file"), Caller("c", "Test", "g"), io))
        assertEquals("/work/file\n", output.out.toString())
        assertEquals(1, directoryReads)
    }
}
