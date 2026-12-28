package receptor.core.cli

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.Exit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import receptor.core.files.PathKindResult

class CommandsTest {
    private val caller = Caller("c1", "Test", "g")

    private val status = object : Command() {
        override val name = "status"
        override val summary = "Show health"
        override val tier = Tier.METADATA
        override suspend fun run(call: Call): Int {
            call.emit(buildJsonObject { put("battery", 80); put("charging", false) })
            return Exit.OK
        }
    }
    private val list = object : Command() {
        override val name = "audit list"
        override val summary = "List audit entries"
        override val tier = Tier.METADATA
        override val listing = true
        override val options = listOf(Opt("actor", "ID", "only this actor"))
        override suspend fun run(call: Call): Int {
            call.emitList((1..5).map { buildJsonObject { put("seq", it); put("actor", call.args.opt("actor") ?: "x") } })
            return Exit.OK
        }
    }

    private fun registry(gate: Gate = Gate { null }) = CommandRegistry({}, gate).apply {
        group("status", "Phone and service health")
        group("audit", "Read the audit log")
        add(status); add(list)
    }

    @Test fun runsAndFormats() = runTest {
        val io = FakeIo()
        assertEquals(0, registry().dispatch(listOf("status"), caller, io))
        assertEquals("battery: 80\ncharging: false\n", io.out.toString())

        val j = FakeIo()
        registry().dispatch(listOf("status", "--json", "--fields", "battery"), caller, j)
        assertEquals("{\"battery\":80}\n", j.out.toString())
    }

    @Test fun listOptions() = runTest {
        val io = FakeIo()
        registry().dispatch(listOf("audit", "list", "--limit", "2", "--actor=me"), caller, io)
        assertEquals("seq\tactor\n1\tme\n2\tme\n", io.out.toString())
    }

    @Test fun bigListsGoToAFile() = runTest {
        val big = object : Command() {
            override val name = "big list"
            override val summary = ""
            override val tier = Tier.METADATA
            override val listing = true
            override suspend fun run(call: Call): Int {
                call.emitList((1..2000).map { buildJsonObject { put("n", it); put("text", "x".repeat(20)) } })
                return Exit.OK
            }
        }
        val reg = CommandRegistry({}) { null }.apply { group("big", ""); add(big) }
        val io = FakeIo()
        reg.dispatch(listOf("big", "list"), caller, io)
        assertTrue(io.out.startsWith("2000 items"), io.out.toString())
        val file = io.files.entries.single()
        assertTrue(file.key.startsWith("~/.receptor/out/big-list-"))
        assertEquals(2001, file.value.toString(Charsets.UTF_8).lines().filter { it.isNotEmpty() }.size)
        val small = FakeIo()
        reg.dispatch(listOf("big", "list", "--limit", "3", "--out", "x.tsv"), caller, small)
        assertEquals("3 items (0 KB) written to x.tsv\n", small.out.toString())
    }

    @Test fun usageErrors() = runTest {
        val io = FakeIo()
        assertEquals(Exit.USAGE, registry().dispatch(listOf("audit", "list", "--bogus"), caller, io))
        assertTrue(io.err.contains("unknown option --bogus"))
        assertEquals(Exit.USAGE, registry().dispatch(listOf("nope"), caller, FakeIo()))
        assertEquals(Exit.USAGE, registry().dispatch(listOf("audit", "list", "--limit", "x"), caller, FakeIo()))
    }

    @Test fun askingForHelpNeverRunsTheCommandWhateverFollowsIt() = runTest {
        val admitted = mutableListOf<Call>()
        val registry = registry { call -> admitted += call; null }
        for (tail in listOf(emptyList(), listOf("--"), listOf("--actor"), listOf("me", "--", "x"), listOf("--limit=x"))) {
            val io = FakeIo()
            assertEquals(Exit.OK, registry.dispatch(listOf("help", "audit", "list") + tail, caller, io))
            assertEquals(list.help(), io.out.toString())
            assertEquals("", io.err.toString())
        }
        assertEquals(emptyList(), admitted)
    }

    @Test fun repeatedHelpWordsPrintTheOverview() = runTest {
        for (words in listOf(listOf("help", "help"), listOf("help", "--help"), listOf("--help", "-h", "help"))) {
            val io = FakeIo()
            assertEquals(Exit.OK, registry().dispatch(words, caller, io))
            assertEquals(registry().overview(caller), io.out.toString())
        }
    }

    @Test fun helpAboutAGroupOrAnUnknownWordAnswersAsBefore() = runTest {
        val group = FakeIo()
        assertEquals(Exit.OK, registry().dispatch(listOf("help", "audit"), caller, group))
        assertTrue(group.out.startsWith("receptor audit: Read the audit log"))
        val unknown = FakeIo()
        assertEquals(Exit.USAGE, registry().dispatch(listOf("help", "nothing"), caller, unknown))
        assertEquals("receptor: unknown command 'nothing'. Run 'receptor help'.\n", unknown.err.toString())
    }

    @Test fun help() = runTest {
        val io = FakeIo()
        registry().dispatch(listOf("help"), caller, io)
        assertTrue(io.out.contains("status    Phone and service health"))
        val g = FakeIo()
        registry().dispatch(listOf("audit"), caller, g)
        assertTrue(g.out.contains("audit list"))
        val c = FakeIo()
        registry().dispatch(listOf("audit", "list", "--help"), caller, c)
        assertTrue(c.out.contains("--limit N"))
    }

    @Test fun gateRefuses() = runTest {
        val io = FakeIo()
        val code = registry { CommandFailure(Exit.DENIED, "no") }.dispatch(listOf("status"), caller, io)
        assertEquals(Exit.DENIED, code)
        assertEquals("", io.out.toString())
    }
}
