package receptor.core.cli

import receptor.core.Exit
import receptor.core.events.EventFilter

object EventInput {
    class Listing(val start: Result<Start>, val type: String?, val filter: Result<EventFilter>)
    class Wait(val after: Result<After>, val timeoutMs: Result<Long>, val type: String?, val filter: Result<EventFilter>)

    sealed interface Start {
        class Sequence(val after: Long) : Start
        class Time(val since: SinceTime) : Start
    }

    sealed interface After {
        data object Latest : After
        class Sequence(val value: Long) : After
    }

    private const val RECENT_MS = 3_600_000L
    private const val DEFAULT_TIMEOUT_SECONDS = 100
    private const val MAX_TIMEOUT_SECONDS = 3000

    fun parseList(args: Args, recordInputFailure: (String) -> Unit) = Listing(
        parseArgument(recordInputFailure) {
            val text = args.opt("since")
            if (text == null) Start.Time(SinceTime.Ago(RECENT_MS))
            else text.toLongOrNull()?.let(Start::Sequence) ?: Start.Time(SinceTime.parse(text, recordInputFailure = recordInputFailure))
        },
        args.opt("type"), parseArgument(recordInputFailure) { parseFilter(args.all("match")) },
    )

    fun parseWait(args: Args, recordInputFailure: (String) -> Unit) = Wait(
        parseArgument(recordInputFailure) {
            args.opt("since")?.let {
                After.Sequence(it.toLongOrNull() ?: throw CommandFailure(Exit.USAGE, "--since takes a sequence number here"))
            } ?: After.Latest
        },
        parseArgument(recordInputFailure) { (args.int("timeout") ?: DEFAULT_TIMEOUT_SECONDS).coerceIn(1, MAX_TIMEOUT_SECONDS) * 1000L },
        args.opt("type"), parseArgument(recordInputFailure) { parseFilter(args.all("match")) },
    )

    fun parseFilter(specs: List<String>): EventFilter = try {
        EventFilter.parse(specs)
    } catch (failure: IllegalArgumentException) {
        throw CommandFailure(Exit.USAGE, failure.message ?: "bad --match")
    }
}
