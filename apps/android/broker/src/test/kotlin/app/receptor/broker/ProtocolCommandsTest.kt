package app.receptor.broker

import app.receptor.broker.commands.BrokerCommands
import app.receptor.broker.commands.Status
import app.receptor.broker.health.HealthStore
import app.receptor.broker.phone.LocalCommand
import app.receptor.broker.storage.BrokerSchema
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.descriptors.elementNames
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.Exit
import receptor.core.ReceptorJson
import receptor.core.auth.Connection
import receptor.core.cli.Caller
import receptor.core.cli.CommandRegistry
import receptor.core.cli.Io
import receptor.core.features.Feature
import receptor.core.features.Features
import receptor.core.policy.AgentMode
import receptor.core.policy.AgentRecord
import receptor.core.policy.AgentStatus
import receptor.core.prefs.StoredKey
import receptor.core.protocol.ProtocolFiles
import receptor.core.wire.BrokerRequest
import kotlin.test.Test
import kotlin.test.assertEquals

class ProtocolCommandsTest {
    @Test fun skillTakesOneOptionalTopicOnAndroid() {
        val entry = listAndroidEntries().single { getName(it) == "skill" }
        assertEquals(ReceptorJson.parseToJsonElement("""{"android":[{"name":"topic","required":false}],"ios":[{"name":"topic","required":false}]}"""), entry["argumentsByPlatform"])
        assertEquals("[topic]", registry.commands().single { it.name == "skill" }.usage)
    }

    private val registry = BrokerCommands.registry(BrokerApp(), { Features(Feature.entries.toSet()) }) { null }

    private fun listAndroidEntries(): List<JsonObject> = ProtocolFiles.getObject("commands.json").getValue("commands").jsonArray
        .map { it.jsonObject }
        .filter { entry -> "android" in entry.getValue("platforms").jsonArray.map { it.jsonPrimitive.content } }

    private fun getName(entry: JsonObject): String = entry.getValue("name").jsonPrimitive.content

    private val connectionRecords = ProtocolFiles.getObject("commands.json").getValue("connectionRecords").jsonObject

    private fun listStrings(o: JsonObject, key: String): List<String> = o.getValue(key).jsonArray.map { it.jsonPrimitive.content }

    private fun getString(o: JsonObject, key: String): String = o.getValue(key).jsonPrimitive.content

    private fun listColumns(table: String): List<String> {
        val statement = BrokerSchema.STATEMENTS.single { it.startsWith("CREATE TABLE $table(") }
        return statement.substringAfter("(").split(",").map { it.trim().substringBefore(' ') }
    }

    private fun isRunInShell(entry: JsonObject): Boolean = entry["runsIn"]?.jsonPrimitive?.content == RUNS_IN_SHELL

    private fun listGroupsInHelp(): List<String> = registry.overview().lines()
        .dropWhile { it != "Groups:" }
        .drop(1)
        .takeWhile { it.isNotBlank() }
        .map { it.trim().substringBefore(' ') }

    private fun listDifferences(pinned: Map<String, Any>, kept: Map<String, Any>): List<String> = pinned.keys.intersect(kept.keys).sorted()
        .filter { pinned.getValue(it) != kept.getValue(it) }
        .map { "$it: protocol file has ${pinned.getValue(it)}, Kotlin has ${kept.getValue(it)}" }

    @Test fun theCommandsAreExactlyTheAndroidCommandsInTheProtocolFile() {
        val pinned = listAndroidEntries().map(::getName)
        val registered = registry.commands().map { it.name }
        assertEquals(pinned.distinct(), pinned, "A command is in the protocol file twice")
        assertEquals(registered.distinct(), registered, "A command is registered twice")
        assertEquals(emptyList(), pinned - registered.toSet(), "In the protocol file but not registered")
        assertEquals(emptyList(), registered - pinned.toSet(), "Registered but not in the protocol file")
    }

    @Test fun eachCommandHasTheTierInTheProtocolFile() {
        val pinned = listAndroidEntries().associate { getName(it) to it.getValue("tier").jsonPrimitive.content }
        val kept = registry.commands().associate { it.name to it.tier.name }
        assertEquals(emptyList(), listDifferences(pinned, kept))
    }

    @Test fun eachCommandAsksAsTheProtocolFileSays() {
        val pinned = listAndroidEntries().associate { getName(it) to it.getValue("asks").jsonPrimitive.boolean }
        val kept = registry.commands().associate { it.name to it.asks }
        assertEquals(emptyList(), listDifferences(pinned, kept))
    }

    @Test fun theShellRunsExactlyTheCommandsThatAreLocalCommandsHere() {
        val pinned = listAndroidEntries().filter(::isRunInShell).map(::getName).sorted()
        val kept = registry.commands().filterIsInstance<LocalCommand>().map { it.name }.sorted()
        assertEquals(pinned, kept)
    }

    @Test fun eachBrokerCommandAcceptsExactlyTheFlagsInTheProtocolFile() {
        val pinned = listAndroidEntries().filterNot(::isRunInShell).associate { entry ->
            getName(entry) to entry.getValue("flags").jsonObject.mapValues { (_, takesValue) -> takesValue.jsonPrimitive.boolean }
        }
        val kept = registry.commands().filterNot { it is LocalCommand }.associate { command -> command.name to command.allOptions().associate { it.name to (it.value != null) } }
        assertEquals(emptyList(), listDifferences(pinned, kept))
    }

    @Test fun theGroupsInHelpAreExactlyTheGroupsInTheProtocolFile() {
        val pinned = ProtocolFiles.getObject("commands.json").getValue("groups").jsonArray.map { it.jsonPrimitive.content }
        assertEquals(pinned, listGroupsInHelp())
    }

    @Test fun theCommandsThatKeepAgentRecordsAreRegisteredCommands() {
        val own = listStrings(connectionRecords, "own")
        val sharedAndOwn = listStrings(connectionRecords, "sharedAndOwn")
        val registered = registry.commands().map { it.name }.toSet()
        assertEquals(emptyList(), (own + sharedAndOwn).filterNot { it in registered })
        assertEquals(emptySet(), own.intersect(sharedAndOwn.toSet()))
    }

    @Test fun theStoredColumnsThatNameAnAgentExist() {
        val jsonFields = mapOf("undo.items" to HealthStore.Item.serializer().descriptor.elementNames.toSet())
        val missing = listStrings(connectionRecords, "storedColumns").filterNot { pinned ->
            val parts = pinned.split('.')
            val hasColumn = parts[1] in listColumns(parts[0])
            if (parts.size == 2) hasColumn else hasColumn && parts[2] in jsonFields[parts[0] + "." + parts[1]].orEmpty()
        }
        assertEquals(emptyList(), missing)
    }

    @Test fun theStoredKeysThatNameAnAgentAreTheOnesInTheProtocolFile() {
        val connection = "<connection id>"
        assertEquals(listOf(
            StoredKey.Family.TRACK_EVERY_MS.toKey(connection).value,
            StoredKey.Family.AGENT_PAUSED.toKey(connection).value,
        ), listStrings(connectionRecords, "storedKeys"))
    }

    @Test fun theTriggerAndHealthNamesAreTheOnesInTheProtocolFile() {
        assertEquals(BrokerRequest.TriggerResult.RUN_ID, getString(connectionRecords, "triggerResultRunKey"))
        assertEquals(HealthStore.FOREIGN_ID_REFUSAL.key, getString(connectionRecords, "healthWriteForeignIdReason"))
    }

    @Test fun statusOmitsPrivateFieldsWithSeveralConnections() = runBlocking {
        val entry = listAndroidEntries().single { getName(it) == AgentStatus.COMMAND }
        val omitted = listStrings(entry, "omittedOutputFields")
        val first = Connection("first", "client-a", "Other", "http://localhost", "grant-a", 0, 0)
        val second = Connection("second", "client-b", "Agent", "http://localhost", "grant-b", 0, 0)
        val agents = mapOf(
            first to AgentRecord.build(AgentMode.READ_ONLY),
            second to AgentRecord.build(AgentMode.TRUSTED),
        ).mapKeys { it.key.id }
        val commands = CommandRegistry({}, { null }).apply {
            add(Status(
                findAgent = agents::get,
                isAgentPaused = { false },
                readPhone = { Status.Phone(false, "Owner", Features(Feature.entries.toSet()), emptyMap(), false, null, null, emptyList(), "none") },
                readLabel = { it },
                readHealth = { JsonObject(emptyMap()) },
            ))
        }
        val caller = Caller(second.id, second.name, second.grant)
        for (flags in listOf(emptyList(), listOf("--all"))) {
            val output = StringBuilder()
            val io = object : Io by ScreenCommandRoutingTest.RecordingIo() {
                override suspend fun out(text: String) { output.append(text) }
            }
            assertEquals(Exit.OK, commands.dispatch(listOf(AgentStatus.COMMAND, "--json") + flags, caller, io))
            val status = ReceptorJson.parseToJsonElement(output.toString()).jsonObject
            assertEquals("Agent (Trusted)", getString(status, "you"))
            assertEquals(emptyList(), omitted.filter(status::containsKey))
        }
    }

    @Test fun aPausedAgentsStatusHasTheFieldsInTheProtocolFile() {
        val status = listAndroidEntries().single { getName(it) == AgentStatus.COMMAND }
        assertEquals(mapOf(AgentStatus.PAUSED_KEY to true), status.getValue("pausedOutputFields").jsonObject.mapValues { it.value.jsonPrimitive.boolean })
    }

    private companion object {
        const val RUNS_IN_SHELL = "shell"
    }
}
