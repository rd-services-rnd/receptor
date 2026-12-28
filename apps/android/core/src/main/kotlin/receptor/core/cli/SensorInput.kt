package receptor.core.cli

import receptor.core.Exit

class SensorInput private constructor(
    val wanted: Result<String>,
    val rate: Result<Rate>,
    val recording: Result<Recording>,
) {
    enum class Rate { NORMAL, UI, GAME, FASTEST }

    sealed interface Recording {
        data object Once : Recording
        class ForDuration(val durationMs: Long) : Recording
    }

    companion object {
        private const val MAX_DURATION_MS = 3_600_000L

        fun parse(args: Args, recordInputFailure: (String) -> Unit) = SensorInput(
            parseArgument(recordInputFailure) { args.positional(0, "sensor type") },
            parseArgument(recordInputFailure) {
                when (args.opt("rate") ?: "normal") {
                    "normal" -> Rate.NORMAL
                    "ui" -> Rate.UI
                    "game" -> Rate.GAME
                    "fastest" -> Rate.FASTEST
                    else -> throw CommandFailure(Exit.USAGE, "--rate is normal, ui, game or fastest")
                }
            },
            parseArgument(recordInputFailure) {
                args.opt("duration")?.let { Recording.ForDuration(Times.duration(it).coerceAtMost(MAX_DURATION_MS)) } ?: Recording.Once
            },
        )
    }
}
