package receptor.core.protocol

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.remote.NarrowResult
import receptor.core.remote.RemoteNarrowing
import receptor.core.remote.SignedNarrowing
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ProtocolNarrowingTest {
    private val narrowing = ProtocolRelay.getSection("narrowing")
    private val fields = ProtocolRelay.listTexts(narrowing.getValue("fields"))

    private val sampleValues = mapOf<String, JsonElement>(
        "seq" to JsonPrimitive(1),
        "kind" to JsonPrimitive("pause"),
        "ref" to JsonPrimitive(""),
        "signature" to JsonPrimitive("A".repeat(86)),
    )

    private fun buildBodyWithout(missing: String?): JsonObject =
        JsonObject(fields.filter { it != missing }.associateWith { checkNotNull(sampleValues[it]) { "No sample value for the narrowing field $it" } })

    @Test fun theNarrowingKindsAreExactlyThoseInTheProtocolFile() {
        assertEquals(ProtocolRelay.listTexts(narrowing.getValue("kinds")).toSet(), RemoteNarrowing.Kind.entries.map { it.wireName }.toSet())
    }

    @Test fun theSignedNarrowingTheRelaySendsIsReadFromExactlyTheFieldsInTheProtocolFile() {
        assertEquals(RemoteNarrowing.Pause, SignedNarrowing.parse(buildBodyWithout(missing = null)).narrowing)
        fields.forEach { field -> assertFailsWith<IllegalArgumentException>("the body without $field") { SignedNarrowing.parse(buildBodyWithout(missing = field)) } }
        assertFailsWith<IllegalArgumentException>("the body with an unlisted field") { SignedNarrowing.parse(JsonObject(buildBodyWithout(missing = null) + ("extra" to JsonPrimitive("x")))) }
    }

    @Test fun theNarrowingResultsAndTheirFieldAreExactlyThoseInTheProtocolFile() {
        assertEquals(narrowing.getValue("resultField").jsonPrimitive.content, NarrowResult.RESULT)
        assertEquals(ProtocolRelay.listTexts(narrowing.getValue("results")).toSet(), NarrowResult.entries.map { it.wireName }.toSet())
    }
}
