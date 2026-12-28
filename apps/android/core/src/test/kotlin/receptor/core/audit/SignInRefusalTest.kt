package receptor.core.audit

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import receptor.core.Clock
import receptor.core.auth.AuthServer
import receptor.core.auth.MemoryOAuthStore
import receptor.core.auth.TokenErrors
import receptor.core.auth.heldPairingWindow
import receptor.core.testIds
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SignInRefusalTest {
    private class Recorded(val action: AuditAction, val detail: String, val outcome: String)

    @Test fun `a refused refresh is recorded so Activity can name the client and the reason`() = runTest {
        val recorded = mutableListOf<Recorded>()
        val server = AuthServer(
            MemoryOAuthStore(), Clock { 1_000L }, {}, log = { action, detail, outcome -> recorded += Recorded(action, detail, outcome) },
            ids = testIds(), recordInputFailure = {}, pairing = heldPairingWindow(),
        )
        val clientId = server.register(buildJsonObject {
            put("client_name", "Claude")
            put("redirect_uris", JsonArray(listOf(JsonPrimitive("https://claude.ai/cb"))))
        }).body["client_id"]!!.jsonPrimitive.content

        val reply = server.token(mapOf("grant_type" to "refresh_token", "refresh_token" to "unknown", "client_id" to clientId), null, "https://phone.example/mcp")

        assertEquals(400, reply.status)
        val entry = recorded.single { it.action == AuditAction.SIGNIN_TOKEN }
        assertEquals(SignInRefusal.OUTCOME, entry.outcome)
        assertEquals(SignInRefusal("Claude", "Refresh token is invalid"), SignInRefusal.find(entry.detail))
    }

    @Test fun `a refusal never records text the caller chose`() = runTest {
        val details = mutableListOf<String>()
        val server = AuthServer(MemoryOAuthStore(), Clock { 1_000L }, {}, log = { _, detail, _ -> details += detail },
            ids = testIds(), recordInputFailure = {}, pairing = heldPairingWindow())
        server.token(mapOf("client_id" to "Claude\u202E", "grant_type" to "Your bank"), null, "https://phone.example/mcp")
        assertEquals(listOf(SignInRefusal.build("unknown client", "?", "Unknown client")), details)
    }

    @Test fun `a client name with a colon is read back whole`() {
        assertEquals(SignInRefusal("Claude: work", "Code is invalid, used or expired"),
            SignInRefusal.find(SignInRefusal.build("Claude: work", "authorization_code", "Code is invalid, used or expired")))
    }

    @Test fun `each refusal reason maps to the cause the owner reads`() {
        assertEquals(SignInRefusal.Cause.REUSED, SignInRefusal("Claude", TokenErrors.REFRESH_REUSED).cause)
        assertEquals(SignInRefusal.Cause.ENDED, SignInRefusal("Claude", TokenErrors.REFRESH_INVALID).cause)
        assertEquals(SignInRefusal.Cause.UNFINISHED, SignInRefusal("Claude", TokenErrors.CODE_INVALID).cause)
        assertEquals(SignInRefusal.Cause.OTHER_ADDRESS, SignInRefusal("Claude", TokenErrors.ISSUED_ELSEWHERE).cause)
        assertEquals(SignInRefusal.Cause.UNEXPLAINED, SignInRefusal("Claude", "Bad client secret").cause)
    }

    @Test fun `a finished sign-in is not read as a refusal`() {
        assertNull(SignInRefusal.find("Claude: sign-in finished"))
    }
}
