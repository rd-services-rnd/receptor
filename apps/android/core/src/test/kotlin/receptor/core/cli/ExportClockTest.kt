package receptor.core.cli

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.Clock
import receptor.core.Exit
import kotlin.test.Test
import kotlin.test.assertEquals

class ExportClockTest {
    private val caller = Caller("test", "Test", "")
    private val row = buildJsonObject { put("text", "x".repeat(Call.BIG_OUTPUT)) }
    private val command = object : Command() {
        override val name = "clock list"
        override val summary = ""
        override val listing = true
        override val tier = Tier.METADATA
        override suspend fun run(call: Call): Int {
            call.emitList(listOf(row))
            return Exit.OK
        }
    }

    @Test fun exportedNamesUseTheSuppliedClockOnceAndKeepSecondTruncation() = runTest {
        for (nowMs in listOf(Long.MIN_VALUE, -1001L, -1L, 0L, 1L, 1234L, Long.MAX_VALUE)) {
            var reads = 0
            val io = FakeIo(Clock { reads++; nowMs })
            val registry = CommandRegistry({}, Gate { null }).apply { add(command) }
            assertEquals(Exit.OK, registry.dispatch(listOf("clock", "list"), caller, io))
            assertEquals(setOf("~/.receptor/out/clock-list-${nowMs / 1000}.tsv"), io.files.keys)
            assertEquals("text\n${"x".repeat(Call.BIG_OUTPUT)}\n", io.files.values.single().toString(Charsets.UTF_8))
            assertEquals(1, reads)
        }
    }

    @Test fun explicitOutputDoesNotReadTheClock() = runTest {
        val io = FakeIo(Clock { error("Clock must stay unused") })
        val registry = CommandRegistry({}, Gate { null }).apply { add(command) }
        assertEquals(Exit.OK, registry.dispatch(listOf("clock", "list", "--out", "chosen.tsv"), caller, io))
        assertEquals(setOf("chosen.tsv"), io.files.keys)
    }
}
