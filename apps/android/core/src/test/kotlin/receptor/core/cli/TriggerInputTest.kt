package receptor.core.cli

import receptor.core.Exit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class TriggerInputTest {
    private val now = 1_800_000_000_000L
    private fun args(vararg values: String) = Args.parse(values.toList(), listOf("on", "run", "webhook", "match", "name", "timeout").map { Opt(it, "VALUE", "") })
    private data class Parsed(val on: String, val action: String, val target: String, val filters: List<String>, val cron: String?, val next: Long?, val timeoutS: Int)
    private fun parse(args: Args): Parsed {
        val input = TriggerInput.parse(args) {}
        val config = input.configuration.getOrThrow()
        val (cron, next) = when (val schedule = config.schedule) {
            is TriggerInput.Schedule.Event -> null to null
            is TriggerInput.Schedule.Scheduled -> schedule.expression to schedule.nextAt(now, java.time.ZoneId.systemDefault())
        }
        return Parsed(config.schedule.on, config.action.kind, config.action.target, config.filters, cron, next, input.timeoutS.getOrThrow())
    }

    @Test fun webhooksNeedAValidHttpsHost() {
        for (url in listOf("https://", "https:///path", "https://bad host", "https://bad_host", "http://example.test")) {
            val input = TriggerInput.parse(args("--on=x", "--webhook=$url")) {}
            assertEquals(Exit.USAGE, assertFailsWith<CommandFailure> { input.configuration.getOrThrow() }.code)
            assertEquals(null, input.webhookHost)
        }
    }

    @Test fun keepsEmptyEventScriptsAndHttpsTargets() {
        assertEquals(Parsed("", "run", "", emptyList(), null, null, 600), parse(args("--on=", "--run=")))
        assertEquals(Parsed("sms", "webhook", "https://example.test/", listOf("name="), null, null, 1), parse(args("--on=sms", "--webhook=https://example.test/", "--match=name=", "--timeout=0")))
        assertEquals(3600, parse(args("--on=x", "--run=x", "--timeout=5000")).timeoutS)
    }

    @Test fun keepsRequiredOnThenActionThenMatchThenCronThenTimeoutErrors() {
        for ((values, message) in listOf(
            arrayOf("--run=x", "--webhook=http://x", "--match=bad") to "--on is required",
            arrayOf("--on=x", "--match=bad") to "give exactly one of --run or --webhook",
            arrayOf("--on=x", "--run=x", "--webhook=https://x") to "give exactly one of --run or --webhook",
            arrayOf("--on=x", "--webhook=HTTPS://x", "--match=bad") to "webhooks must be https",
            arrayOf("--on=cron:bad", "--run=x", "--match=bad", "--timeout=bad") to "'bad' isn't key=value, key!=value or key~text",
            arrayOf("--on=cron:bad", "--run=x", "--timeout=bad") to "cron needs 5 fields: minute hour day month weekday, e.g. '0 8 * * mon-fri'",
        )) {
            val failure = assertFailsWith<CommandFailure> { parse(args(*values)) }
            assertEquals(Exit.USAGE, failure.code)
            assertEquals(message, failure.message)
        }
        assertEquals("--timeout needs a whole number, got 'bad'", assertFailsWith<UsageException> { parse(args("--on=x", "--run=x", "--timeout=bad")) }.message)
    }

    @Test fun keepsTrimmedCronAndNextMinute() {
        val parsed = parse(args("--on=cron:  * * * * *  ", "--run=script"))
        assertEquals("cron", parsed.on)
        assertEquals("* * * * *", parsed.cron)
        assertEquals(1_800_000_060_000L, parsed.next)
    }
    @Test fun keepsDescriptionFieldsAndLogsKeptFailuresWithoutTheirInput() {
        val events = mutableListOf<String>()
        val input = TriggerInput.parse(args("--webhook=private url", "--timeout=private", "--name="), events::add)
        assertEquals("", input.onText)
        assertEquals(null, input.script)
        assertEquals(null, input.webhookHost)
        assertEquals("", input.name)
        assertEquals(true, input.configuration.isFailure)
        assertEquals(true, input.timeoutS.isFailure)
        assertEquals(List(2) { "Invalid command arguments" }, events)
        val valid = TriggerInput.parse(args("--on=x", "--webhook=https://example.test/path")) {}
        assertEquals("example.test", valid.webhookHost)
    }
    @Test fun removeKeepsEmptyIdsAndExactMissingIdText() {
        assertEquals("", TriggerInput.parseRemove(args("")) {}.getOrThrow())
        assertEquals("missing trigger id or name", assertFailsWith<UsageException> { TriggerInput.parseRemove(args()) {}.getOrThrow() }.message)
    }
}
