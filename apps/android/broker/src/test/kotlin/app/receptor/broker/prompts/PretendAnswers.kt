package app.receptor.broker.prompts

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import receptor.core.Clock
import receptor.core.Exit
import receptor.core.ReceptorJson
import receptor.core.cli.Caller
import receptor.core.cli.CommandRegistry
import receptor.core.cli.FakeIo

internal class PretendAnswers(private val commands: CommandRegistry, private val clock: Clock) {
    class Output(val exit: Int, val out: String, val err: String)

    val answers = mutableListOf<JsonObject>()

    suspend fun run(vararg words: String): Output {
        val io = FakeIo(clock)
        return Output(commands.dispatch(words.toList(), CALLER, io), io.out.toString(), io.err.toString())
    }

    suspend fun addText(command: String, args: List<String> = emptyList(), given: List<String> = emptyList(), flags: Map<String, JsonElement> = emptyMap()) {
        val words = command.split(' ') + args + given
        val asJson = run(*words.toTypedArray(), "--json")
        val asText = run(*words.toTypedArray())
        if (asJson.toText() != asText.toText()) add(command, args, flags + ("json" to JsonPrimitive(true)), asJson)
        add(command, args, flags, asText)
    }

    suspend fun addRefusal(command: String, args: List<String> = emptyList()) {
        if (run(*(command.split(' ') + args).toTypedArray()).exit == Exit.DENIED) addText(command, args)
    }

    fun addRows(command: String, args: List<String> = emptyList(), flags: Map<String, JsonElement> = emptyMap(), vararg fields: Pair<String, JsonElement?>) {
        answers += buildAnswer(command, args, flags, *fields)
    }

    private fun add(command: String, args: List<String>, flags: Map<String, JsonElement>, output: Output) {
        answers += buildAnswer(command, args, flags, "text" to JsonPrimitive(output.toText()), "exit" to output.exit.takeIf { it != Exit.OK }?.let(::JsonPrimitive))
    }

    private fun Output.toText() = out + err

    private fun buildAnswer(command: String, args: List<String>, flags: Map<String, JsonElement>, vararg fields: Pair<String, JsonElement?>) = JsonObject(
        (listOf(
            "command" to JsonPrimitive(command),
            "args" to JsonArray(args.map(::JsonPrimitive)).takeIf { it.isNotEmpty() },
            "flags" to JsonObject(flags).takeIf { it.isNotEmpty() },
        ) + fields).mapNotNull { (key, value) -> value?.let { key to it } }.toMap(),
    )

    companion object {
        val CALLER = Caller("agent", "Claude", "")
        val GIVEN: JsonElement = JsonPrimitive(true)
        val LEFT_OUT: JsonElement = JsonNull

        fun readRow(output: Output): JsonObject = ReceptorJson.parseToJsonElement(output.out.lineSequence().first()).jsonObject

        fun buildNote(text: String, shownWhen: String? = null): JsonElement =
            if (shownWhen == null) JsonPrimitive(text) else JsonObject(mapOf("when" to JsonPrimitive(shownWhen), "text" to JsonPrimitive(text)))

        fun listNotes(error: String): List<String> = error.lines().filter { it.isNotBlank() }
    }
}
