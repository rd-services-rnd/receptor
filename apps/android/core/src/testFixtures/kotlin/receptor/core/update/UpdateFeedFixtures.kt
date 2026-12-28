package receptor.core.update

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

object UpdateFeedFixtures {
    val sampleFields: Map<String, JsonElement> = mapOf(
        UpdateFeedEntry.VERSION to JsonPrimitive("0.3.61"),
        UpdateFeedEntry.BUILD to JsonPrimitive(61),
        UpdateFeedEntry.COMMIT to JsonPrimitive("a64715e" + "0".repeat(33)),
        UpdateFeedEntry.DATE to JsonPrimitive("2026-11-23"),
        UpdateFeedEntry.NOTES to JsonArray(listOf(JsonPrimitive("Updates install on the phone"))),
        UpdateFeedEntry.SIZE to JsonPrimitive(3),
        UpdateFeedEntry.SHA256 to JsonPrimitive("039058c6f2c0cb492c533b0a4d14ef77cc0f78abccced5287d84a1a2011cfb81"),
        UpdateFeedEntry.RUNTIME to JsonObject(mapOf(
            UpdateFeedEntry.SIZE to JsonPrimitive(4),
            UpdateFeedEntry.SHA256 to JsonPrimitive("e".repeat(64)),
        )),
        UpdateFeedEntry.SANDBOXES to JsonObject(emptyMap()),
    )

    val sampleApk = byteArrayOf(1, 2, 3)

    fun buildFields(vararg changes: Pair<String, JsonElement?>): JsonObject {
        val fields = sampleFields.toMutableMap()
        changes.forEach { (key, value) -> if (value == null) fields.remove(key) else fields[key] = value }
        return JsonObject(fields)
    }

    fun buildEntry(vararg changes: Pair<String, JsonElement?>): UpdateFeedEntry = UpdateFeedEntry.parse(buildFields(*changes))
}
