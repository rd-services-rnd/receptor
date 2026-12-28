package receptor.core.auth

import receptor.core.testIds
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import receptor.core.Clock
import receptor.core.Ids
import receptor.core.ReceptorJson
import kotlinx.serialization.json.jsonObject
import receptor.core.sha256B64Url
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class MatchNumberTest {
    private fun sequence(vararg ints: Int): Ids {
        var i = 0
        return Ids({}, { bound -> ints[i++ % ints.size] % bound })
    }

    @Test fun offersThreeDifferentTwoDigitChoicesThatIncludeTheAnswer() {
        repeat(200) {
            val match = MatchNumber.build(testIds())
            assertEquals(MatchNumber.CHOICE_COUNT, match.choices.toSet().size)
            assertTrue(match.answer in match.choices)
            assertTrue(match.choices.all { it.length == 2 && it.toInt() in 10..99 })
        }
    }

    @Test fun skipsARepeatedNumberWhenBuildingChoices() {
        val match = MatchNumber.build(sequence(32, 32, 7, 50, 0, 0, 0))
        assertEquals(setOf("42", "17", "60"), match.choices.toSet())
        assertEquals("42", match.answer)
    }

    @Test fun theAnswerIsNotAlwaysInTheSamePlace() {
        val places = (1..200).map { MatchNumber.build(testIds()).let { m -> m.choices.indexOf(m.answer) } }.toSet()
        assertEquals(setOf(0, 1, 2), places)
    }

    @Test fun onlyTheAnswerMatches() {
        val match = MatchNumber.build(testIds())
        assertTrue(match.isAnswer(match.answer))
        match.choices.filter { it != match.answer }.forEach { assertFalse(match.isAnswer(it)) }
        assertFalse(match.isAnswer(""))
    }

    @Test fun theBrowserAndThePhoneGetTheSameNumber() = runTest {
        val pendings = mutableListOf<PendingAuthorization>()
        val server = AuthServer(MemoryOAuthStore(), Clock { 0 }, { pendings += it }, recordInputFailure = {}, ids = testIds(), pairing = heldPairingWindow())
        val clientId = server.register(buildJsonObject {
            put("client_name", "Claude")
            put("redirect_uris", JsonArray(listOf(JsonPrimitive(REDIRECT))))
        }).body["client_id"]!!.jsonPrimitive.content
        val started = server.authorizeFromTestSource(mapOf(
            "client_id" to clientId, "redirect_uri" to REDIRECT, "response_type" to "code",
            "code_challenge" to sha256B64Url("a".repeat(50)), "code_challenge_method" to "S256",
        ), null, "https://phone.example", "https://phone.example/mcp")
        val shown = assertNotNull(started.matchNumber)
        assertEquals(shown, pendings.single().match.answer)
        assertEquals(shown, server.poll(started.pendingId!!).matchNumber)
        val frame = ReceptorJson.encodeToJsonElement(AuthorizeReply.serializer(), started).jsonObject
        assertEquals(shown, frame["matchNumber"]!!.jsonPrimitive.content)
        assertEquals(shown, ReceptorJson.decodeFromJsonElement(AuthorizeReply.serializer(), frame).matchNumber)
    }

    @Test fun onlyTwoDigitNumbersAreShown() {
        assertTrue(MatchNumber.isShowable("42"))
        listOf("", "7", "07", "100", "4a", "<b>").forEach { assertFalse(MatchNumber.isShowable(it)) }
    }

    private companion object {
        const val REDIRECT = "https://claude.ai/api/mcp/auth_callback"
    }
}
