package receptor.core.items

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.Clock
import receptor.core.ReceptorJson
import receptor.core.cli.Caller
import receptor.core.cli.Command
import receptor.core.cli.CommandRegistry
import receptor.core.cli.FakeIo
import receptor.core.protocol.ProtocolFiles

class ReadHarness(nowMs: Long, commands: List<Command>) {
    private val clock = Clock { nowMs }
    private val registry = CommandRegistry({}, { null }).apply { commands.forEach(::add) }
    var io = FakeIo(clock)
        private set

    suspend fun run(vararg words: String): Int = runAsText(*words, "--json")

    suspend fun runAsText(vararg words: String): Int {
        io = FakeIo(clock)
        return registry.dispatch(words.toList(), Caller("a", "Agent", ""), io)
    }

    val rows: List<JsonObject> get() = io.out.toString().lines().filter { it.isNotBlank() }.map { ReceptorJson.parseToJsonElement(it).jsonObject }
    val output: String get() = io.out.toString()
    val error: String get() = io.err.toString()

    companion object {
        fun listPinnedFields(command: String): List<String> {
            val entry = ProtocolFiles.getObject("commands.json").getValue("commands").jsonArray.map { it.jsonObject }
                .filter { entry -> entry.getValue("platforms").jsonArray.any { it.jsonPrimitive.content == "android" } }
                .single { it.getValue("name").jsonPrimitive.content == command }
            val isOnBothPhones = entry.getValue("platforms").jsonArray.any { it.jsonPrimitive.content == "ios" }
            val iphoneOnly = if (isOnBothPhones) entry["outputFieldsOnlyBecause"]?.jsonObject?.keys.orEmpty() else emptySet()
            return entry.getValue("outputFields").jsonArray.map { it.jsonPrimitive.content } - iphoneOnly
        }
    }
}
