package app.receptor.broker.commands

import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import receptor.core.Exit
import receptor.core.cli.Args
import receptor.core.cli.BatchInput
import receptor.core.cli.CommandFlag
import receptor.core.cli.CommandRegistry
import receptor.core.cli.Call
import receptor.core.cli.Command
import receptor.core.cli.CommandFailure
import receptor.core.cli.Opt
import receptor.core.cli.Tier
import receptor.core.cli.UsageException
import receptor.core.policy.Policy

class Batch(
    private val getRegistry: () -> CommandRegistry,
    private val recordCommand: (Call, Int, CommandFailure?) -> Unit,
    private val policy: () -> Policy,
) : Command() {
    constructor(app: BrokerApp, policy: () -> Policy) : this({ app.commands }, app::recordCommand, policy)

    override val arguments = CommandFlag.KEEP_GOING.parser
    override val name = "batch"
    override val summary = "Run several commands as one job, with one request"
    override val tier = Tier.METADATA
    override val asks = true
    override val options = listOf(Opt(CommandFlag.KEEP_GOING.option, null, "carry on after a step fails"))
    override val details = """
        Reads the steps from stdin, one receptor command per line (without the word receptor):
          receptor batch --why "You asked me to tell everyone" <<'EOF'
          sms send Sam "Dinner moved to 7:30."
          sms send Priya "Dinner moved to 7:30."
          EOF
        Receptor reads the whole list first. If any steps ask, the owner gets one request
        listing them; on approval the list runs in order, once. At most 50 steps, 20 that ask.
        It stops at the first failure unless --keep-going, and says where.
    """.trimIndent()

    override suspend fun run(call: Call): Int {
        val input = BatchInput.parse(call.io.stdin()) { BrokerLog.recordFailure(it) }
        val registry = getRegistry()
        val approved = mutableSetOf<String>()
        val caller = call.caller.copy(preApproved = approved)
        val stepsCheckedBeforeAsking = input.steps.mapIndexed { i, parsed ->
            val words = parsed.getOrThrow()
            val (cmd, rest) = registry.match(words) ?: throw UsageException("step ${i + 1}: unknown command '${words.take(2).joinToString(" ")}'")
            val args = try { Args.parse(rest, cmd.allOptions()) } catch (e: UsageException) { throw UsageException("step ${i + 1}: ${e.message}") }
            val step = Call(cmd, args, caller, call.io, rest) { BrokerLog.recordFailure(it) }
            try { cmd.check(step) } catch (e: CommandFailure) {
                throw CommandFailure(e.code, "step ${i + 1} (${cmd.name}): ${e.message}", e.refusal, e.hint)
            }
            words to step
        }
        val batchCall = Call(this, call.args, caller, call.io, call.rawArgs) { BrokerLog.recordFailure(it) }
        policy().askBatch(batchCall, stepsCheckedBeforeAsking.map { it.second })?.let { throw it }

        val keepGoing = call.arguments(arguments)
        val results = mutableListOf<String>()
        var firstFailure: Int? = null
        for ((i, pair) in stepsCheckedBeforeAsking.withIndex()) {
            val (argv, step) = pair
            val line = Policy.commandLine(step).removePrefix("receptor ")
            val out = StringBuilder()
            val io = object : receptor.core.cli.Io by call.io {
                override suspend fun out(text: String) { out.append(text) }
            }
            val code = registry.dispatch(argv, caller, io) { c, exit, failure -> recordCommand(c, exit, failure) }
            val said = out.toString().trimEnd('\n')
            if (code == 0) results += when {
                said.isEmpty() -> "${i + 1} ok       $line"
                '\n' !in said && said.length <= 100 -> "${i + 1} ok       $said"
                else -> "${i + 1} ok       $line\n" + said.lines().joinToString("\n") { "           $it" }
            }
            else {
                results += "${i + 1} failed   $line (exit $code)"
                if (firstFailure == null) firstFailure = code
                if (!keepGoing) {
                    val done = (1..i).joinToString(", ").ifEmpty { "none" }
                    results += "           Done: $done. Not run: ${if (i + 1 < stepsCheckedBeforeAsking.size) "${i + 2} to ${stepsCheckedBeforeAsking.size}" else "none after ${i + 1}"}."
                    break
                }
            }
        }
        call.out(results.joinToString("\n"))
        return firstFailure ?: Exit.OK
    }

}
