package receptor.core.auth

import receptor.core.testIds
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import receptor.core.Clock
import receptor.core.sha256B64Url
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ClientNameTest {
    @Test fun dropsBidirectionalOverridesAndIsolates() {
        assertEquals("Claudegpj.exe", ClientName.parse("Claude\u202Egpj.exe"))
        assertEquals("Claude", ClientName.parse("\u2066Claude\u2069"))
    }

    @Test fun dropsControlAndInvisibleCharacters() {
        assertEquals("Claude", ClientName.parse("Cl\u0000au\u200Bde\u0007"))
    }

    @Test fun turnsLineBreaksAndRunsOfSpaceIntoOneSpace() {
        assertEquals("Reconnect Claude? read and act", ClientName.parse("Reconnect\nClaude?\u2028 read\t\tand  act"))
    }

    @Test fun trimsAndCutsToTheLimit() {
        assertEquals("a".repeat(ClientName.LIMIT), ClientName.parse("  " + "a".repeat(ClientName.LIMIT + 5) + "  "))
    }

    @Test fun aNameOfOnlyHiddenCharactersIsMissing() {
        assertNull(ClientName.parse("\u202E\u200B \n"))
        assertNull(ClientName.parse(null))
    }

    @Test fun keepsOrdinaryNamesInAnyScript() {
        assertEquals("Claude Code — 日本語 Ñandú", ClientName.parse("Claude Code — 日本語 Ñandú"))
    }

    @Test fun registrationStoresTheCleanedName() = runTest {
        val store = MemoryOAuthStore()
        val server = AuthServer(store, Clock { 0 }, {}, recordInputFailure = {}, ids = testIds(), pairing = heldPairingWindow())
        val reply = server.register(buildJsonObject {
            put("client_name", "Claude\u202E\nCode")
            put("redirect_uris", JsonArray(listOf(JsonPrimitive("https://claude.ai/api/mcp/auth_callback"))))
        })
        assertEquals("Claude Code", reply.body["client_name"]!!.jsonPrimitive.content)
        assertEquals("Claude Code", store.client(reply.body["client_id"]!!.jsonPrimitive.content)!!.clientName)
    }

    @Test fun aMetadataDocumentNameIsCleanedToo() {
        val id = "https://client.example/meta.json"
        val reference = ClientReference.parse(id, buildJsonObject {
            put("client_id", id)
            put("client_name", "\u202EClaude")
            put("redirect_uris", JsonArray(listOf(JsonPrimitive("https://client.example/cb"))))
        }) {}
        assertEquals("Claude", (reference as ClientReference.Metadata).name)
    }

    @Test fun theNameShownOnThePhoneIsCleanedEvenForAClientStoredBefore() = runTest {
        val store = MemoryOAuthStore()
        store.putClient(OAuthClient("rc_old", "Claude\u202E\nCode", listOf("https://claude.ai/api/mcp/auth_callback"), null, 0))
        val pendings = mutableListOf<PendingAuthorization>()
        val server = AuthServer(store, Clock { 0 }, { pendings += it }, recordInputFailure = {}, ids = testIds(), pairing = heldPairingWindow())
        server.authorizeFromTestSource(mapOf(
            "client_id" to "rc_old", "redirect_uri" to "https://claude.ai/api/mcp/auth_callback", "response_type" to "code",
            "code_challenge" to sha256B64Url("a".repeat(50)), "code_challenge_method" to "S256",
        ), null, "https://phone.example", "https://phone.example/mcp")
        assertEquals("Claude Code", pendings.single().clientName)
    }
}
