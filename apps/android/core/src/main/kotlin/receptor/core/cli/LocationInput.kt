package receptor.core.cli

import receptor.core.Exit

class LocationInput private constructor(val quality: Result<Quality>, val timeoutMs: Result<Long>) {
    enum class Quality { HIGH, BALANCED, LOW }

    companion object {
        private const val DEFAULT_TIMEOUT_SECONDS = 30
        private const val MAX_TIMEOUT_SECONDS = 300

        fun parse(args: Args, recordInputFailure: (String) -> Unit) = LocationInput(
            parseArgument(recordInputFailure) {
                when (args.opt("power") ?: "high") {
                    "high" -> Quality.HIGH
                    "balanced" -> Quality.BALANCED
                    "low" -> Quality.LOW
                    else -> throw CommandFailure(Exit.USAGE, "--power is high, balanced or low")
                }
            },
            parseArgument(recordInputFailure) { (args.int("timeout") ?: DEFAULT_TIMEOUT_SECONDS).coerceIn(1, MAX_TIMEOUT_SECONDS) * 1000L },
        )
    }
}
