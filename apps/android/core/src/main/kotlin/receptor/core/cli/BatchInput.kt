package receptor.core.cli

class BatchInput private constructor(val steps: List<Result<List<String>>>) {
    companion object {
        private const val MAX_STEPS = 50

        fun parse(bytes: ByteArray, recordInputFailure: (String) -> Unit): BatchInput {
            val lines = bytes.toString(Charsets.UTF_8).lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
            if (lines.isEmpty()) throw UsageException("no steps: give one receptor command per line on stdin")
            if (lines.size > MAX_STEPS) throw UsageException("at most $MAX_STEPS steps in one batch (this has ${lines.size})")
            return BatchInput(lines.mapIndexed { i, line ->
                parseArgument(recordInputFailure) {
                    val argv = try { BatchWords.parse(line) } catch (e: IllegalArgumentException) { throw UsageException("step ${i + 1}: ${e.message}") }
                    val words = if (argv.firstOrNull() == "receptor") argv.drop(1) else argv
                    if (words.firstOrNull() == "batch") throw UsageException("step ${i + 1}: a batch can't contain another batch")
                    words
                }
            })
        }
    }
}
