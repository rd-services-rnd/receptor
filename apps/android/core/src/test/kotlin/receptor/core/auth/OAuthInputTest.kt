package receptor.core.auth

import kotlinx.serialization.json.jsonObject
import receptor.core.ReceptorJson
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull

class OAuthInputTest {
    private val failures = mutableListOf<String>()
    private fun obj(text: String) = ReceptorJson.parseToJsonElement(text).jsonObject
    private fun basic(value: String) = "Basic " + Base64.getEncoder().encodeToString(value.toByteArray())

    @Test fun basicDecodingKeepsEmptyCredentialsEscapesAndTheFirstColon() {
        val cases = listOf(
            "" to null, "Bearer ignored" to null, basic("no-colon") to null,
            basic(":") to ("" to ""), basic("a:b:c") to ("a" to "b:c"),
            basic("a%3Ab:c+d%2B") to ("a:b" to "c d+"), basic("a:b") + "  " to ("a" to "b"),
        )
        for ((input, expected) in cases) assertEquals(expected, BasicCredentials.parse(input, failures::add)?.toPair())
        assertNull(BasicCredentials.parse(null, failures::add))
        assertEquals(emptyList(), failures)
        assertFailsWith<IllegalArgumentException> { BasicCredentials.parse(basic("%:secret"), failures::add) }
        assertFailsWith<IllegalArgumentException> { BasicCredentials.parse(basic("client:%GG"), failures::add) }
    }

    @Test fun invalidBasicEncodingRecordsOneStableEventAndKeepsTheFormFallback() {
        assertNull(BasicCredentials.parse("Basic sensitive-invalid!", failures::add))
        assertEquals(listOf("Invalid OAuth Basic encoding"), failures)
        val token = TokenInput.parse(mapOf("client_id" to "form", "client_secret" to "secret"), null, "resource")
        assertEquals("form", token.clientId)
        assertEquals("secret", token.secret)
        assertIs<TokenGrant.Refused>(token.grant)
    }

    @Test fun metadataBodiesKeepObjectsAndRejectAllOtherShapes() {
        for (input in listOf("null", "true", "17", "\"text\"", "[]")) {
            assertEquals(ClientMetadataBody.Invalid, ClientMetadataBody.parse(input, failures::add))
        }
        val document = assertIs<ClientMetadataBody.Document>(ClientMetadataBody.parse("{\"unknown\":true}", failures::add))
        assertEquals(obj("{\"unknown\":true}"), document.metadata)
        assertEquals(emptyList(), failures)
        assertEquals(ClientMetadataBody.Invalid, ClientMetadataBody.parse("private malformed input", failures::add))
        assertEquals(listOf("Invalid OAuth client metadata JSON"), failures)
    }

    @Test fun anAppsRedirectIsNamedByItsSchemeNotByTheHostItClaims() {
        fun receiver(uri: String) = OAuthUriInput.parse(uri, failures::add).receiver
        assertEquals("com.evil.app://", receiver("com.evil.app://claude.ai/callback"))
        assertEquals("com.example.app://", receiver("com.example.app:/callback"))
        assertEquals("claude.ai", receiver("https://claude.ai/callback"))
        assertEquals("localhost", receiver("HTTP://localhost:3000/callback"))
        assertNull(receiver(""))
    }

    @Test fun aSchemeSpelledLikeASiteIsStillShownAsAScheme() {
        assertEquals("claude.ai://", OAuthUriInput.parse("claude.ai:/callback", failures::add).receiver)
        assertEquals("claude.ai://", OAuthUriInput.parse("Claude.AI:callback", failures::add).receiver)
    }

    @Test fun anAddressThatCannotBeReadNamesNoReceiver() {
        assertNull(OAuthUriInput.parse("https://claude.ai/ call back", failures::add).receiver)
        assertNull(OAuthUriInput.parse("https:///callback", failures::add).receiver)
    }

    @Test fun anAppWithoutANameIsCalledByItsSchemeNotByTheHostItClaims() {
        fun name(redirect: String) = assertIs<RegistrationInput.Client>(RegistrationInput.parse(obj("""{"redirect_uris":["$redirect"]}"""), failures::add)).name
        assertEquals("com.evil.app://", name("com.evil.app://claude.ai/callback"))
        assertEquals("claude.ai", name("https://claude.ai/callback"))
    }

    @Test fun malformedUrisRecordStableEventsAndRetainExactMatchBehaviour() {
        val invalid = OAuthUriInput.parse("https://private invalid/callback", failures::add)
        assertIs<OAuthUriInput.Invalid>(invalid)
        assertEquals(false, invalid.isRedirectAllowed)
        assertNull(invalid.host)
        assertEquals(true, invalid.matchesRedirect(invalid))
        val other = OAuthUriInput.parse("https://other.example/callback", failures::add)
        assertEquals(false, invalid.matchesRedirect(other))
        assertEquals(listOf("Invalid OAuth URI"), failures)
    }

    @Test fun registrationParsesPermissivePrimitiveListsAndKeepsTheFirstBadRedirect() {
        val accepted = RegistrationInput.parse(obj("""{"redirect_uris":[null,{},"com.example:callback"],"client_name":false}"""), failures::add)
        val client = assertIs<RegistrationInput.Client>(accepted)
        assertEquals(listOf("com.example:callback"), client.redirectUris)
        assertEquals("false", client.name)
        assertEquals("none", client.authMethod)
        val refused = assertIs<RegistrationInput.Refused>(RegistrationInput.parse(obj("""{"redirect_uris":["http://remote.example/cb","https://allowed.example/cb"]}"""), failures::add))
        assertEquals(AuthServer.oauthError(400, "invalid_redirect_uri", "Redirect URI not allowed: http://remote.example/cb"), refused.reply)
        assertEquals(emptyList(), failures)
    }

    @Test fun authorisationRetainsDeferredRefusalsAfterParsingAllBoundaryFields() {
        val input = AuthorizationInput.parse(mapOf("client_id" to "client", "state" to "", "response_type" to "other"), null, "resource", failures::add)
        assertEquals("client", assertIs<ClientReference.Registered>(input.client).id)
        assertEquals("", input.state)
        assertNull(input.redirectUri)
        val refused = assertIs<AuthorizationRequest.Refused>(input.request)
        assertEquals("unsupported_response_type", refused.code)
        assertEquals("Only response_type=code is supported", refused.description)
        assertEquals(emptyList(), failures)
    }

    @Test fun tokenParsingKeepsBasicPrecedenceAndMissingVerifierAsItsOwnState() {
        val input = TokenInput.parse(mapOf("client_id" to "form", "client_secret" to "form-secret", "grant_type" to "authorization_code", "code" to "", "redirect_uri" to "", "resource" to "resource/"), "" to "", "resource")
        assertEquals("", input.clientId)
        assertEquals("", input.secret)
        assertEquals(true, input.isResourceAllowed)
        assertEquals("authorization_code", input.grantName)
        val grant = assertIs<TokenGrant.Code>(input.grant)
        assertEquals("", grant.code)
        assertEquals("", grant.redirectUri)
        assertEquals(CodeVerifier.Missing, grant.verifier)
        assertEquals(emptyList(), failures)
    }
}
