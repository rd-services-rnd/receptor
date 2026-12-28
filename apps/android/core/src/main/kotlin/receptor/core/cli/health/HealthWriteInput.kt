package receptor.core.cli.health

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import receptor.core.Exit
import receptor.core.ReceptorJson
import receptor.core.cli.Args
import receptor.core.cli.CommandFailure
import receptor.core.cli.parseArgument

class HealthWriteInput private constructor(
    val name: String,
    val type: Result<WritableHealthType>,
    val source: Result<Source>,
    val fields: Map<String, String>,
    val hasFromOption: Boolean,
) {
    sealed interface Source {
        class Record(val input: HealthRecordInput) : Source
        data object Stdin : Source
    }

    companion object {
        const val MAX_RECORDS = 500

        fun parse(args: Args, recordInputFailure: (String) -> Unit): HealthWriteInput {
            val fields = (listOf("id") + HealthRecordInput.OPTION_NAMES).mapNotNull { key -> args.opt(key)?.let { key to it } }.toMap()
            val type = parseArgument(recordInputFailure) {
                WritableHealthType.parse(args.positional(0, "record type (weight, body_fat, exercise or nutrition)"))
            }
            val from = args.opt("from")
            val source = when (from) {
                null -> type.map { Source.Record(HealthRecordInput.parse(it, fields, "", recordInputFailure)) }
                "-" -> Result.success(Source.Stdin)
                else -> parseArgument(recordInputFailure) { throw CommandFailure(Exit.USAGE, "--from takes - (stdin); use: --from - < file.jsonl") }
            }
            return HealthWriteInput(args.positionals.firstOrNull().orEmpty(), type, source, fields, from != null)
        }

        fun parseJsonLines(bytes: ByteArray): List<Map<String, String>> {
            val rows = bytes.toString(Charsets.UTF_8).lines().filter { it.isNotBlank() }.mapIndexed { n, line ->
                val value = try {
                    ReceptorJson.parseToJsonElement(line) as JsonObject
                } catch (failure: Exception) {
                    throw CommandFailure(Exit.USAGE, "line ${n + 1} isn't a JSON object")
                }
                value.mapNotNull { (key, field) -> (field as? JsonPrimitive)?.content?.let { key to it } }.toMap()
            }
            if (rows.isEmpty()) throw CommandFailure(Exit.USAGE, "no records to write")
            if (rows.size > MAX_RECORDS) throw CommandFailure(Exit.USAGE, "at most $MAX_RECORDS records in one call")
            return rows
        }

        fun parseRecords(bytes: ByteArray, type: WritableHealthType, recordInputFailure: (String) -> Unit): List<HealthRecordInput> {
            val rows = parseJsonLines(bytes)
            return rows.mapIndexed { n, fields -> HealthRecordInput.parse(type, fields, if (rows.size > 1) "item ${n + 1}: " else "", recordInputFailure) }
        }
    }
}
