package receptor.core.cli

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.Exit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class OutputArgumentTest {
    private val caller = Caller("connection", "Test", "")
    private val rows = listOf(
        buildJsonObject { put("id", 1); put("text", "a\tb\nc") },
        buildJsonObject { put("id", 2); put("extra", true) },
    )

    private fun command(records: List<JsonObject> = rows, single: Boolean = false) = object : Command() {
        override val name = "probe"
        override val summary = ""
        override val tier = Tier.READ
        override val listing = true
        override suspend fun run(call: Call): Int {
            if (single) call.emit(records.first()) else call.emitList(records, "empty")
            return Exit.OK
        }
    }

    private suspend fun dispatch(args: List<String>, records: List<JsonObject> = rows, single: Boolean = false, gate: Gate = Gate { null }): Pair<Int, FakeIo> {
        val io = FakeIo()
        val registry = CommandRegistry({}, gate).apply { add(command(records, single)) }
        return registry.dispatch(listOf("probe") + args, caller, io) to io
    }

    @Test fun keepsFieldOrderMissingFieldsAndDuplicateFieldSelection() = runTest {
        val (_, table) = dispatch(listOf("--fields= text ,missing,id,text , ,"))
        assertEquals("text\tmissing\tid\na b c\t\t1\n\t\t2\n", table.out.toString())
        val (_, json) = dispatch(listOf("--json", "--fields=missing,id"))
        assertEquals("{\"missing\":null,\"id\":1}\n{\"missing\":null,\"id\":2}\n", json.out.toString())
        val (_, empty) = dispatch(listOf("--json", "--fields= , "))
        assertEquals("{}\n{}\n", empty.out.toString())
    }

    @Test fun keepsEmptyOutputAndForcedFileOrder() = runTest {
        val (_, text) = dispatch(listOf("--limit=0", "--out=ignored"))
        assertEquals("empty\n", text.out.toString())
        assertEquals(emptyMap(), text.files)
        val (_, json) = dispatch(listOf("--limit=0", "--out=empty.jsonl", "--json"))
        assertEquals("0 items (0 KB) written to empty.jsonl\n", json.out.toString())
        assertEquals("", json.files.getValue("empty.jsonl").toString(Charsets.UTF_8))
        val (_, fields) = dispatch(listOf("--out=chosen", "--fields=id"))
        assertEquals("2 items (0 KB) written to chosen\n", fields.out.toString())
        assertEquals("id\n1\n2\n", fields.files.getValue("chosen").toString(Charsets.UTF_8))
    }

    @Test fun keepsExactLimitErrorsAndGatePrecedence() = runTest {
        for (raw in listOf("bad", "2147483648", " 1 ")) {
            val (code, io) = dispatch(listOf("--limit=$raw"))
            assertEquals(Exit.USAGE, code)
            assertEquals("receptor probe: --limit needs a whole number, got '$raw'\nRun 'receptor probe --help'.\n", io.err.toString())
        }
        val (negativeCode, negative) = dispatch(listOf("--limit=-1", "--json"))
        assertEquals(Exit.SOFTWARE, negativeCode)
        assertEquals("receptor probe: internal error: IllegalArgumentException: Requested element count -1 is less than zero.\n", negative.err.toString())
        val (refusedCode, refused) = dispatch(listOf("--limit=bad", "--json"), gate = Gate { Reasons.fail(Reason.PAUSED, "Paused.") })
        assertEquals(Exit.UNAVAILABLE, refusedCode)
        assertEquals("{\"error\":\"paused\",\"message\":\"Paused.\",\"exit\":69}\n", refused.err.toString())
    }

    @Test fun singleRecordsIgnoreListingLimitAndOutButKeepFields() = runTest {
        val (code, io) = dispatch(listOf("--limit=bad", "--out=ignored", "--json", "--fields=id"), single = true)
        assertEquals(Exit.OK, code)
        assertEquals("{\"id\":1}\n", io.out.toString())
        assertEquals(emptyMap(), io.files)
    }

    @Test fun keepsBigOutputThresholdAndPreviewLineCounts() = runTest {
        val text = "x".repeat(Call.BIG_OUTPUT - 6)
        val (_, exact) = dispatch(emptyList(), listOf(buildJsonObject { put("text", text) }))
        assertEquals("text\n$text\n", exact.out.toString())
        assertTrue(exact.files.isEmpty())
        val (_, big) = dispatch(emptyList(), listOf(buildJsonObject { put("text", text + "x") }))
        val file = big.files.entries.single()
        assertTrue(file.key.startsWith("~/.receptor/out/probe-"))
        assertTrue(file.key.endsWith(".tsv"))
        assertEquals("text\n${text}x\n", file.value.toString(Charsets.UTF_8))
        assertEquals("1 items (16 KB) written to ${file.key}\nFirst lines:\ntext\n${text}x\n\n", big.out.toString())
    }

    @Test fun unusedInvalidLimitsRecordOneStableEventWithoutChangingTheReply() = runTest {
        val failures = mutableListOf<String>()
        val io = FakeIo()
        val registry = CommandRegistry(failures::add, Gate { null }).apply { add(command(single = true)) }
        assertEquals(Exit.OK, registry.dispatch(listOf("probe", "--limit=bad", "--json"), caller, io))
        assertEquals("{\"id\":1,\"text\":\"a\\tb\\nc\"}\n", io.out.toString())
        assertEquals(listOf("Invalid command arguments"), failures)
        failures.clear()
        val refused = CommandRegistry(failures::add, Gate { Reasons.fail(Reason.PAUSED, "Paused.") }).apply { add(command()) }
        assertEquals(Exit.UNAVAILABLE, refused.dispatch(listOf("probe", "--limit=bad"), caller, FakeIo()))
        assertEquals(listOf("Invalid command arguments", "Command refused"), failures)
    }
}
