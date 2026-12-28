package app.receptor.broker

import app.receptor.broker.health.HealthRecordTypes
import app.receptor.broker.health.dailyHealthMeasures
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.protocol.ProtocolFiles
import kotlin.test.Test
import kotlin.test.assertEquals

class ProtocolHealthTypesTest {
    private val pinned = ProtocolFiles.getObject("health-types.json").getValue("types").jsonArray.map { it.jsonObject }
        .filter { type -> type.getValue("platforms").jsonArray.any { it.jsonPrimitive.content == "android" } }

    @Test
    fun `health types and their daily units match the shared list`() {
        assertEquals(pinned.map { it.getValue("name").jsonPrimitive.content }.toSet(), HealthRecordTypes.all.keys)
        assertEquals(
            pinned.filter { "dailyUnit" in it }.associate { it.getValue("name").jsonPrimitive.content to it.getValue("dailyUnit").jsonPrimitive.content },
            dailyHealthMeasures.mapValues { it.value.unit },
        )
    }
}
