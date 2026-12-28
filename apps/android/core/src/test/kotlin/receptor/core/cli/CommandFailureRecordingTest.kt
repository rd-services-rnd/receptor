package receptor.core.cli

import kotlinx.coroutines.test.runTest
import receptor.core.Exit
import kotlin.test.Test
import kotlin.test.assertEquals

class CommandFailureRecordingTest {
    @Test fun absorbedCommandFailureRecordsOneStableEventWithoutExceptionDetails() = runTest {
        val events = mutableListOf<String>()
        val registry = CommandRegistry(events::add, Gate { null }).apply {
            add(object : Command() {
                override val name = "fail"
                override val summary = ""
                override val tier = Tier.METADATA
                override suspend fun run(call: Call): Int = error("private test content")
            })
        }
        val io = FakeIo()
        val code = registry.dispatch(listOf("fail"), Caller("test", "Test", ""), io)
        assertEquals(Exit.SOFTWARE, code)
        assertEquals("receptor fail: internal error: IllegalStateException: private test content\n", io.err.toString())
        assertEquals(listOf("Command execution failed"), events)
    }
}
