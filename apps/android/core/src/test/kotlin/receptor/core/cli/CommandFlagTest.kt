package receptor.core.cli

import kotlinx.coroutines.test.runTest
import receptor.core.Exit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class CommandFlagTest {
    private fun parse(name: String, vararg words: String): Boolean {
        val flag = CommandFlag.entries.first { it.option == name }
        return flag.parser.parse(Args.parse(words.toList(), listOf(Opt(name, null, ""))), ArgumentContext(null, null)) {}
    }

    @Test fun flagsKeepDefaultsRepeatedValuesAndPositionalSeparation() {
        for (name in listOf("all", "keep-going")) {
            assertEquals(false, parse(name))
            assertEquals(true, parse(name, "--$name", "--$name"))
            assertEquals(false, parse(name, "--", "--$name"))
        }
    }

    @Test fun flagsRejectInlineValuesWithExactText() {
        for (name in listOf("all", "keep-going")) {
            assertEquals("--$name takes no value", assertFailsWith<UsageException> { parse(name, "--$name=false") }.message)
        }
    }
    @Test fun dispatchKeepsFlagOutputAndLexicalErrorBeforeTheGate() = runTest {
        for (name in listOf("all", "keep-going")) {
            val command = object : Command() {
                override val name = "probe"
                override val summary = ""
                override val tier = Tier.READ
                override val options = listOf(Opt(name, null, ""))
                override val arguments = CommandFlag.entries.first { it.option == name }.parser
                override suspend fun run(call: Call): Int { call.out(call.arguments(arguments).toString()); return Exit.OK }
            }
            val registry = CommandRegistry({}) { null }.apply { add(command) }
            val caller = Caller("test", "Test", "")
            for ((words, expected) in listOf(emptyList<String>() to "false\n", listOf("--$name") to "true\n")) {
                val io = FakeIo()
                assertEquals(Exit.OK, registry.dispatch(listOf("probe") + words, caller, io))
                assertEquals(expected, io.out.toString())
                assertEquals("", io.err.toString())
            }
            val io = FakeIo()
            val denied = CommandRegistry({}) { Reasons.fail(Reason.PAUSED, "Paused.") }.apply { add(command) }
            assertEquals(Exit.USAGE, denied.dispatch(listOf("probe", "--$name=false"), caller, io))
            assertEquals("receptor probe: --$name takes no value\nRun 'receptor probe --help'.\n", io.err.toString())
        }
    }
}

