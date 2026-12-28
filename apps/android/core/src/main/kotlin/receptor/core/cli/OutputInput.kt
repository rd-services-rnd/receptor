package receptor.core.cli

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject

class OutputInput private constructor(
    val isJson: Boolean,
    val limit: Result<Int?>,
    val fields: Fields,
    val path: String?,
) {
    sealed interface Fields {
        fun select(record: JsonObject): JsonObject

        data object All : Fields {
            override fun select(record: JsonObject) = record
        }

        class Selected(private val names: List<String>) : Fields {
            override fun select(record: JsonObject) = JsonObject(names.associateWith { record[it] ?: JsonNull })
        }
    }

    companion object {
        val ARGUMENTS = ArgumentParser(::parse)

        fun parse(args: Args, recordInputFailure: (String) -> Unit) = OutputInput(
            args.flag("json"),
            parseArgument(recordInputFailure) { args.int("limit") },
            args.opt("fields")?.let { Fields.Selected(it.split(',').map(String::trim).filter(String::isNotEmpty)) } ?: Fields.All,
            args.opt("out"),
        )
    }
}
