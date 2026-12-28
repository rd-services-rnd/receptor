package receptor.core.cli

import kotlinx.coroutines.test.runTest
import receptor.core.Exit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ArgumentBoundaryTest {
    private val options = listOf(Opt("number", "N", ""), Opt("json", null, ""))

    @Test fun parsesOptionsAndPositionalsWithoutDiscardingRepeatedValues() {
        val args = Args.parse(listOf("first", "--number=1", "--number", "-2", "--json", "--", "--number", "last"), options)
        assertEquals(listOf("first", "--number", "last"), args.positionals)
        assertEquals(listOf("1", "-2"), args.all("number"))
        assertEquals(-2, args.int("number"))
        assertEquals(true, args.flag("json"))
    }

    @Test fun optionErrorsKeepTheirExactTextAndOrder() {
        val cases = mapOf(
            listOf("--missing", "--json=yes") to "unknown option --missing",
            listOf("--json=yes") to "--json takes no value",
            listOf("--number") to "--number needs a value (N)",
            listOf("-n") to "unknown option -n (use --long-form options)",
        )
        cases.forEach { (argv, message) ->
            assertEquals(message, assertFailsWith<UsageException> { Args.parse(argv, options) }.message)
        }
        val args = Args.parse(listOf("--number", "2147483648"), options)
        assertEquals("--number needs a whole number, got '2147483648'", assertFailsWith<UsageException> { args.int("number") }.message)
        assertEquals("missing point", assertFailsWith<UsageException> { args.positional(0, "point") }.message)
    }

    @Test fun helpAndGateKeepPrecedenceOverSemanticErrors() = runTest {
        val events = mutableListOf<String>()
        val command = object : Command() {
            override val name = "probe"
            override val summary = "Probe"
            override val tier = Tier.READ
            override val options = this@ArgumentBoundaryTest.options
            override suspend fun check(call: Call) { events += "check" }
            override suspend fun run(call: Call): Int {
                events += "run"
                call.args.int("number")
                return Exit.OK
            }
        }
        var denial: CommandFailure? = Reasons.fail(Reason.PAUSED, "Access is paused.", "Open Receptor.")
        val registry = CommandRegistry({}) { events += "gate"; denial }.apply { add(command) }
        val caller = Caller("connection", "Test", "grant")
        val help = FakeIo()
        assertEquals(Exit.OK, registry.dispatch(listOf("probe", "--number=x", "--help"), caller, help))
        assertEquals(command.help(), help.out.toString())
        assertEquals(emptyList(), events)
        val refused = FakeIo()
        assertEquals(Exit.UNAVAILABLE, registry.dispatch(listOf("probe", "--number=x", "--json"), caller, refused))
        assertEquals("{\"error\":\"paused\",\"message\":\"Access is paused.\",\"hint\":\"Open Receptor.\",\"exit\":69}\n", refused.err.toString())
        assertEquals(listOf("check", "gate"), events)
        denial = null
        events.clear()
        val invalid = FakeIo()
        assertEquals(Exit.USAGE, registry.dispatch(listOf("probe", "--number=x"), caller, invalid))
        assertEquals("receptor probe: --number needs a whole number, got 'x'\nRun 'receptor probe --help'.\n", invalid.err.toString())
        assertEquals(listOf("check", "gate", "run"), events)
    }
    @Test fun semanticParsingHappensOnceAndKeepsFailuresBehindTheGate() = runTest {
        val events = mutableListOf<String>()
        val failures = mutableListOf<String>()
        val parser = ArgumentParser { args, record ->
            events += "parse"
            parseArgument(record) { args.int("number") }
        }
        val command = object : Command() {
            override val name = "probe"
            override val summary = ""
            override val tier = Tier.READ
            override val options = this@ArgumentBoundaryTest.options
            override val arguments = parser
            override suspend fun check(call: Call) { events += "check" }
            override suspend fun run(call: Call): Int {
                events += "run"
                val number = call.arguments(arguments).getOrThrow()
                assertEquals(number, call.arguments(arguments).getOrThrow())
                call.out(number.toString())
                return Exit.OK
            }
        }
        var denial: CommandFailure? = Reasons.fail(Reason.PAUSED, "Access is paused.")
        val registry = CommandRegistry(failures::add) { events += "gate"; denial }.apply { add(command) }
        val caller = Caller("connection", "Test", "grant")
        assertEquals(Exit.OK, registry.dispatch(listOf("probe", "--number=x", "--help"), caller, FakeIo()))
        assertEquals(emptyList(), events)
        assertEquals(emptyList(), failures)
        val refused = FakeIo()
        assertEquals(Exit.UNAVAILABLE, registry.dispatch(listOf("probe", "--number=x"), caller, refused))
        assertEquals("receptor probe: paused: Access is paused.\n", refused.err.toString())
        assertEquals(listOf("parse", "check", "gate"), events)
        assertEquals(listOf("Invalid command arguments", "Command refused"), failures)
        denial = null
        events.clear()
        val invalid = FakeIo()
        assertEquals(Exit.USAGE, registry.dispatch(listOf("probe", "--number=x"), caller, invalid))
        assertEquals("receptor probe: --number needs a whole number, got 'x'\nRun 'receptor probe --help'.\n", invalid.err.toString())
        assertEquals(listOf("parse", "check", "gate", "run"), events)
        events.clear()
        val valid = FakeIo()
        assertEquals(Exit.OK, registry.dispatch(listOf("probe", "--number=7"), caller, valid))
        assertEquals("7\n", valid.out.toString())
        assertEquals(listOf("parse", "check", "gate", "run"), events)
    }

}
