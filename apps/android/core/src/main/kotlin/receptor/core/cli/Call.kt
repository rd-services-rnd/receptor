package receptor.core.cli

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import receptor.core.ReceptorJson
import receptor.core.activity.ActivitySubject
import receptor.core.changes.PreparedChange
import receptor.core.policy.CameraAccess

class Call(
    val command: Command,
    val args: Args,
    val caller: Caller,
    val io: Io,
    val rawArgs: List<String> = emptyList(),
    val recordInputFailure: (String) -> Unit,
) {
    private val argumentParser = command.arguments
    private val argumentContext = if (argumentParser == null) ArgumentContext(null, null) else ArgumentContext(io.cwd, io.home)
    private val output = OutputInput.ARGUMENTS.parse(args, argumentContext, recordInputFailure)
    private val parsedArguments = argumentParser?.parse(args, argumentContext, recordInputFailure)

    fun <T> arguments(parser: ArgumentParser<T>): T {
        require(command.arguments === parser)
        @Suppress("UNCHECKED_CAST")
        return parsedArguments as T
    }

    internal var photoDeadlineMs = 0L
    internal var photoSaved = false

    var cameraAccess = CameraAccess.BLOCKED
        internal set

    var isApprovedByOwner = false
        internal set

    var preparedChange: PreparedChange? = null
        internal set

    var unaskedNotice: (() -> Unit)? = null
        internal set

    var activitySubject: ActivitySubject? = null

    var firstAdmittedPackage: String? = null
        private set

    fun recordAdmittedPackage(packageName: String) {
        if (firstAdmittedPackage == null) firstAdmittedPackage = packageName
    }

    val json get() = output.isJson
    val limit get() = output.limit.getOrThrow()
    val outputPath get() = output.path

    val extra: MutableMap<String, String> = java.util.concurrent.ConcurrentHashMap()

    suspend fun out(text: String) = io.out(if (text.endsWith("\n")) text else text + "\n")
    suspend fun err(text: String) = io.err(if (text.endsWith("\n")) text else text + "\n")

    suspend fun emit(record: JsonObject) {
        val r = filterFields(record)
        if (json) out(ReceptorJson.encodeToString(JsonObject.serializer(), r))
        else out(r.entries.joinToString("\n") { (k, v) -> "$k: ${plain(v)}" })
    }

    suspend fun emitList(records: List<JsonObject>, empty: String = EMPTY_LIST) {
        val limited = limit?.let { records.take(it) } ?: records
        val rows = limited.map(::filterFields)
        if (rows.isEmpty() && !json) { out(empty); return }
        val text = if (json) {
            rows.joinToString("") { ReceptorJson.encodeToString(JsonObject.serializer(), it) + "\n" }
        } else {
            val columns = rows.flatMap { it.keys }.distinct()
            val sb = StringBuilder(columns.joinToString("\t")).append('\n')
            rows.forEach { row -> sb.append(columns.joinToString("\t") { c -> row[c]?.let(::plain).orEmpty().replace('\t', ' ').replace('\n', ' ') }).append('\n') }
            sb.toString()
        }
        val target = outputPath
        if (target == null && text.length <= BIG_OUTPUT) { io.out(text); return }
        val bytes = text.toByteArray()
        val name = target ?: "~/.receptor/out/${command.name.replace(' ', '-')}-${io.clock.now() / 1000}.${if (json) "jsonl" else "tsv"}"
        val path = io.writeFile(name, bytes)
        val preview = text.lineSequence().take(PREVIEW_LINES + if (json) 0 else 1).joinToString("\n")
        io.out("${rows.size} items (${bytes.size / 1024} KB) written to $path\n" +
            if (target == null) "First lines:\n$preview\n" else "")
    }

    private fun filterFields(record: JsonObject): JsonObject = output.fields.select(record)

    companion object {
        const val EMPTY_LIST = "(none)"
        const val BIG_OUTPUT = 16 * 1024
        const val PREVIEW_LINES = 10

        fun plain(v: JsonElement): String = when (v) {
            is JsonPrimitive -> v.contentOrNull ?: ""
            is JsonNull -> ""
            is JsonArray -> v.joinToString(",") { plain(it) }
            is JsonObject -> ReceptorJson.encodeToString(JsonObject.serializer(), v)
        }
    }
}
