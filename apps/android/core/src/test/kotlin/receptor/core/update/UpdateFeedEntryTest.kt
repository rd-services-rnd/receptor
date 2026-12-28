package receptor.core.update

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonObject
import receptor.core.sandbox.SandboxSlot
import receptor.core.update.UpdateFeedFixtures.buildEntry
import receptor.core.update.UpdateFeedFixtures.buildFields
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class UpdateFeedEntryTest {
    @Test fun `a feed entry with every field in shape is read whole`() {
        val entry = buildEntry()
        assertEquals("0.3.61", entry.version)
        assertEquals(61L, entry.build)
        assertEquals(LocalDate.of(2026, 11, 23), entry.date)
        assertEquals(listOf("Updates install on the phone"), entry.notes)
        assertEquals(3L, entry.sizeBytes)
        assertEquals(UpdateFeedEntry.ApkDigest(4L, "e".repeat(64)), entry.runtime)
        assertEquals("a64715e", entry.commit.take(7))
    }

    @Test fun `malformed runtime digests are refused`() {
        val digest = JsonObject(mapOf("size" to JsonPrimitive(3), "sha256" to JsonPrimitive("a".repeat(64))))
        for (invalid in listOf(
            JsonPrimitive(3),
            JsonObject(digest - "size"),
            JsonObject(digest + ("extra" to JsonPrimitive(1))),
            JsonObject(digest + ("size" to JsonPrimitive(0))),
            JsonObject(digest + ("sha256" to JsonPrimitive("bad"))),
        )) {
            assertFailsWith<IllegalArgumentException> { buildEntry(UpdateFeedEntry.RUNTIME to invalid) }
        }
    }

    @Test fun `an entry with an empty sandbox field offers no sandboxes`() {
        assertEquals(emptyMap(), buildEntry().sandboxes)
    }

    @Test fun `sandbox digests go through the feed and wire format`() {
        val slot = SandboxSlot.ONLINE1
        val digest = UpdateFeedEntry.ApkDigest(19, "a".repeat(64))
        val entry = buildEntry().copy(sandboxes = mapOf(slot to digest))
        val parsed = UpdateFeedResult.parseWire(UpdateFeedResult.Found(entry).toWire()) as UpdateFeedResult.Found
        assertEquals(mapOf(slot to digest), parsed.entry.sandboxes)
    }

    @Test fun `unknown slots and malformed sandbox entries are refused`() {
        val digest = JsonObject(mapOf("size" to JsonPrimitive(3), "sha256" to JsonPrimitive("a".repeat(64))))
        val slot = SandboxSlot.OFFLINE1.key
        for (invalid in listOf(
            JsonObject(mapOf("unknown" to digest)),
            JsonObject(mapOf(slot to JsonPrimitive(3))),
            JsonObject(mapOf(slot to JsonObject(digest - "size"))),
            JsonObject(mapOf(slot to JsonObject(digest + ("size" to JsonPrimitive(0))))),
            JsonObject(mapOf(slot to JsonObject(digest + ("sha256" to JsonPrimitive("bad"))))),
        )) {
            assertFailsWith<IllegalArgumentException> { buildEntry(UpdateFeedEntry.SANDBOXES to invalid) }
        }
    }

    @Test fun `an entry written to JSON reads back the same`() {
        val entry = buildEntry()
        assertEquals(entry, UpdateFeedEntry.parse(entry.toJson()))
    }

    @Test fun `an entry with no notes is read`() {
        assertEquals(emptyList(), buildEntry(UpdateFeedEntry.NOTES to JsonArray(emptyList())).notes)
    }

    @Test fun `a missing or extra field is refused`() {
        UpdateFeedEntry.FIELDS.forEach { field ->
            assertFailsWith<IllegalArgumentException>(field) { UpdateFeedEntry.parse(buildFields(field to null)) }
        }
        assertFailsWith<IllegalArgumentException> { UpdateFeedEntry.parse(buildFields("apk" to JsonPrimitive("https://example.test/receptor.apk"))) }
    }

    @Test fun `fields out of shape are refused`() {
        val bad = listOf(
            UpdateFeedEntry.VERSION to JsonPrimitive("0.3"),
            UpdateFeedEntry.VERSION to JsonPrimitive(61),
            UpdateFeedEntry.BUILD to JsonPrimitive(0),
            UpdateFeedEntry.BUILD to JsonPrimitive("61"),
            UpdateFeedEntry.BUILD to JsonPrimitive(1.5),
            UpdateFeedEntry.BUILD to JsonPrimitive(UpdateFeedEntry.MAX_BUILD + 1),
            UpdateFeedEntry.COMMIT to JsonPrimitive("a64715e"),
            UpdateFeedEntry.COMMIT to JsonPrimitive("A".repeat(40)),
            UpdateFeedEntry.DATE to JsonPrimitive("2026-11-31"),
            UpdateFeedEntry.DATE to JsonPrimitive("23 Nov 2026"),
            UpdateFeedEntry.NOTES to JsonPrimitive("one note"),
            UpdateFeedEntry.NOTES to JsonArray(listOf(JsonPrimitive(" "))),
            UpdateFeedEntry.NOTES to JsonArray(listOf(JsonPrimitive("x".repeat(UpdateFeedEntry.MAX_NOTE_CHARS + 1)))),
            UpdateFeedEntry.NOTES to JsonArray(List(UpdateFeedEntry.MAX_NOTES + 1) { JsonPrimitive("note") }),
            UpdateFeedEntry.NOTES to JsonArray(listOf(JsonPrimitive(7))),
            UpdateFeedEntry.SIZE to JsonPrimitive(0),
            UpdateFeedEntry.SIZE to JsonPrimitive(UpdateFeedEntry.MAX_APK_BYTES + 1),
            UpdateFeedEntry.SHA256 to JsonPrimitive("0".repeat(63)),
            UpdateFeedEntry.SHA256 to JsonPrimitive("G".repeat(64)),
        )
        bad.forEach { change -> assertFailsWith<IllegalArgumentException>(change.toString()) { buildEntry(change) } }
    }
}
