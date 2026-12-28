package app.receptor.broker

import app.receptor.broker.commands.Status
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.Exit
import receptor.core.ReceptorJson
import receptor.core.cli.Caller
import receptor.core.cli.CommandRegistry
import receptor.core.cli.FakeIo
import receptor.core.features.Features
import receptor.core.shared.PhotoSearchAvailability.UNAVAILABLE
import receptor.core.shared.PhotoSearchSettings
import receptor.core.shared.PhotoSearchState
import kotlin.test.Test
import kotlin.test.assertEquals

class StatusPhotoSearchTest {
    @Test fun unavailableSearchesReportOffEvenWithBothSettingsSavedOn() {
        val state = PhotoSearchState(PhotoSearchSettings(true, true), UNAVAILABLE, UNAVAILABLE)
        assertEquals("photo subject search: off, photo text search: off", state.toStatusLine())
    }

    @Test fun bothOutputFormatsReportEachCombinationOfPhotoSearchSwitches() = runBlocking {
        val cases = mapOf(
            PhotoSearchSettings(false, false) to "photo subject search: off, photo text search: off",
            PhotoSearchSettings(true, false) to "photo subject search: on, photo text search: off",
            PhotoSearchSettings(false, true) to "photo subject search: off, photo text search: on",
            PhotoSearchSettings(true, true) to "photo subject search: on, photo text search: on",
        )
        val caller = Caller("a", "Agent", "grant")
        for ((settings, expected) in cases) {
            val commands = CommandRegistry({}, { null }).apply {
                add(Status(
                    findAgent = { null },
                    isAgentPaused = { false },
                    readPhone = { Status.Phone(false, "Owner", Features.BASE, emptyMap(), false, null, null, emptyList(), "none", settings.toStatusLine()) },
                    readLabel = { it },
                    readHealth = { JsonObject(emptyMap()) },
                ))
            }
            val json = FakeIo()
            assertEquals(Exit.OK, commands.dispatch(listOf("status", "--json"), caller, json))
            val fields = ReceptorJson.parseToJsonElement(json.out.toString()).jsonObject
            assertEquals(expected, fields.getValue("photo_search").jsonPrimitive.content)
            val plain = FakeIo()
            assertEquals(Exit.OK, commands.dispatch(listOf("status"), caller, plain))
            assertEquals("photo_search: $expected", plain.out.lines().single { it.startsWith("photo_search:") })
        }
    }
}
