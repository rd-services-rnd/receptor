package receptor.core.update

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import receptor.core.update.UpdateFeedFixtures.buildEntry
import receptor.core.update.UpdateFeedFixtures.buildFields
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class UpdateFeedResultTest {
    private val failures = mutableListOf<String>()
    private fun reply(status: Int, body: String) = UpdateFeedResult.parseReply(status, body, failures::add)

    @Test fun `a feed the relay serves is found`() {
        assertEquals(UpdateFeedResult.Found(buildEntry()), reply(200, buildFields().toString()))
        assertEquals(emptyList(), failures)
    }

    @Test fun `a malformed feed is a failure and leaves a log line`() {
        assertEquals(UpdateFeedResult.Failed, reply(200, buildFields(UpdateFeedEntry.SHA256 to JsonPrimitive("x")).toString()))
        assertEquals(UpdateFeedResult.Failed, reply(200, "not json"))
        assertEquals(listOf("Update feed entry parsing failed", "Update feed reply parsing failed"), failures)
    }

    @Test fun `the relay's answers without a feed are told apart`() {
        assertEquals(UpdateFeedResult.NoFeed, reply(404, """{"error":"no_feed"}"""))
        assertEquals(UpdateFeedResult.Failed, reply(404, "Not found"))
        assertEquals(UpdateFeedResult.Refused, reply(401, "Unknown phone"))
        assertEquals(UpdateFeedResult.Failed, reply(503, ""))
    }

    @Test fun `each result crosses the wire unchanged`() {
        listOf(UpdateFeedResult.Found(buildEntry()), UpdateFeedResult.NoFeed, UpdateFeedResult.Refused, UpdateFeedResult.Failed).forEach {
            assertEquals(it, UpdateFeedResult.parseWire(it.toWire()))
        }
    }

    @Test fun `an unknown or malformed wire result is refused`() {
        val malformed = listOf(
            JsonObject(mapOf("result" to JsonPrimitive("later"))),
            JsonObject(mapOf("result" to JsonPrimitive("found"))),
            JsonObject(mapOf("result" to JsonPrimitive("found"), "feed" to buildFields(UpdateFeedEntry.BUILD to JsonPrimitive(0)))),
            JsonObject(emptyMap()),
        )
        malformed.forEach { assertFailsWith<IllegalArgumentException>(it.toString()) { UpdateFeedResult.parseWire(it) } }
    }
}
