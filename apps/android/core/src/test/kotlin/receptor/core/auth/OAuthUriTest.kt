package receptor.core.auth

import kotlin.test.Test
import receptor.core.expected.CaseTable
import receptor.core.expected.ExpectedText

class OAuthUriTest {
    private val uris = listOf(
        "", "not a uri", "https://", "https://client.example/cb", "HTTPS://client.example/cb", "https://client.example/cb#fragment",
        "http://localhost/cb", "http://localhost:1234/cb", "http://localhost:5678/cb", "http://LOCALHOST:1234/cb",
        "http://127.0.0.1/cb?a=1", "http://127.0.0.1:80/cb?a=1", "http://127.0.0.1/cb?a=2", "http://127.0.0.1/cb#fragment",
        "http://[::1]:1234/cb", "http://[::1]:5678/cb", "http://[::1]/cb", "http://remote.example/cb", "HTTP://localhost/cb",
        "com.example:/callback", "com.example:callback", "com.example:callback#fragment", "custom:callback", "file:/path",
        "data:text/plain,hello", "javascript:alert(1)", "https://client.example/%zz", "//client.example/cb", "https://user@client.example/cb",
        "http://localhost/cb?", "http://localhost/cb", "http://localhost:80/cb", "http://localhost/cb/", "https://bad host/cb",
    )

    @Test fun redirectAcceptanceAndMatchingKeepCasePortsFragmentsAndMalformedUris() {
        val table = CaseTable("registered", "requested")
        val allowed = CaseTable("redirect")
        for (uri in uris) {
            allowed.add(if (OAuthUriInput.parse(uri, recordInputFailure = {}).isRedirectAllowed) "allowed" else "refused", uri)
            for (requested in uris) table.add(if (AuthServer.redirectMatches(uri, OAuthUriInput.parse(requested, recordInputFailure = {}), recordInputFailure = {})) "matches" else "does not match", uri, requested)
        }
        ExpectedText.requireMatch(this, "oauth-redirects.txt", allowed.render() + "\n" + table.render())
    }
}
