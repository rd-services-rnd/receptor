package receptor.core.auth

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import receptor.core.Clock
import receptor.core.gateway.ApprovalReply
import receptor.core.sha256B64Url
import receptor.core.testIds
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class RestartedPhoneTest {
    private val store = MemoryOAuthStore()
    private val issuer = "https://phone.example"
    private val resource = "$issuer/mcp"

    private fun start() = AuthServer(store, Clock { 1_000_000L }, {}, ids = testIds(), recordInputFailure = {}, pairing = heldPairingWindow(), pollWaitMs = 0)

    @Test fun `a phone that restarted ends the sign-in it was asked about before`() = runTest {
        val beforeRestart = start()
        val clientId = beforeRestart.register(buildJsonObject {
            put("client_name", "Claude")
            put("redirect_uris", JsonArray(listOf(JsonPrimitive("https://claude.ai/cb"))))
        }).body["client_id"]!!.jsonPrimitive.content
        val asked = beforeRestart.authorizeFromTestSource(mapOf(
            "client_id" to clientId, "redirect_uri" to "https://claude.ai/cb", "response_type" to "code",
            "code_challenge" to sha256B64Url("a".repeat(50)), "code_challenge_method" to "S256", "resource" to resource,
        ), null, issuer, resource)
        assertIs<ApprovalReply.Waiting>(ApprovalReply.build(beforeRestart.poll(asked.pendingId!!, issuer)))
        assertEquals(ApprovalReply.Refused(reason = null), ApprovalReply.build(start().poll(asked.pendingId, issuer)))
    }
}
