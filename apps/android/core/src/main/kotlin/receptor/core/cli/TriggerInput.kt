package receptor.core.cli

import receptor.core.Exit
import receptor.core.events.Cron
import java.net.URI
import java.net.URISyntaxException
import java.time.ZoneId

class TriggerInput private constructor(
    val onText: String,
    val script: String?,
    val webhookHost: String?,
    val configuration: Result<Configuration>,
    val timeoutS: Result<Int>,
    val name: String?,
) {
    class Configuration(val action: Action, val schedule: Schedule, val filters: List<String>)

    sealed class Action(val kind: String, val target: String) {
        class Run(script: String) : Action(RUN, script)
        class Webhook(url: String) : Action(WEBHOOK, url)

        companion object {
            const val RUN = "run"
            const val WEBHOOK = "webhook"
        }
    }

    sealed class Schedule(val on: String) {
        class Event(on: String) : Schedule(on)
        class Scheduled(val expression: String, private val cron: Cron) : Schedule("cron") {
            fun nextAt(nowMs: Long, zone: ZoneId): Long = try {
                cron.next(nowMs, zone)
            } catch (failure: IllegalArgumentException) {
                throw CommandFailure(Exit.USAGE, failure.message ?: "bad cron")
            } ?: throw CommandFailure(Exit.USAGE, "that cron expression never fires")
        }
    }

    companion object {
        private const val DEFAULT_TIMEOUT_SECONDS = 600
        private const val MAX_TIMEOUT_SECONDS = 3600

        fun parseRemove(args: Args, recordInputFailure: (String) -> Unit): Result<String> =
            parseArgument(recordInputFailure) { args.positional(0, "trigger id or name") }

        fun parse(args: Args, recordInputFailure: (String) -> Unit): TriggerInput {
            val on = args.opt("on")
            val script = args.opt("run")
            val hook = args.opt("webhook")
            var host: String? = null
            val configuration = parseArgument(recordInputFailure) {
                if (on == null) throw CommandFailure(Exit.USAGE, "--on is required")
                val action = when {
                    script != null && hook == null -> Action.Run(script)
                    script == null && hook != null -> {
                        val uri = try {
                            URI(hook)
                        } catch (failure: URISyntaxException) {
                            throw CommandFailure(Exit.USAGE, "Invalid webhook URL")
                        }
                        if (uri.scheme != "https") throw CommandFailure(Exit.USAGE, "webhooks must be https")
                        if (uri.host.isNullOrBlank()) throw CommandFailure(Exit.USAGE, "Webhooks need a host")
                        host = uri.host
                        Action.Webhook(hook)
                    }
                    else -> throw CommandFailure(Exit.USAGE, "give exactly one of --run or --webhook")
                }
                val filters = args.all("match")
                EventInput.parseFilter(filters)
                val schedule = if (on.startsWith("cron:")) {
                    val expression = on.removePrefix("cron:").trim()
                    val cron = try { Cron.parse(expression) } catch (failure: IllegalArgumentException) {
                        throw CommandFailure(Exit.USAGE, failure.message ?: "bad cron")
                    }
                    Schedule.Scheduled(expression, cron)
                } else Schedule.Event(on)
                Configuration(action, schedule, filters)
            }
            return TriggerInput(on.orEmpty(), script, host, configuration,
                parseArgument(recordInputFailure) { (args.int("timeout") ?: DEFAULT_TIMEOUT_SECONDS).coerceIn(1, MAX_TIMEOUT_SECONDS) }, args.opt("name"))
        }
    }
}
