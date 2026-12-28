package receptor.server.http

import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.parameters
import io.ktor.server.testing.ApplicationTestBuilder
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.ReceptorJson
import receptor.core.auth.AuthServer
import receptor.core.auth.PendingAuthorization
import receptor.core.sha256B64Url
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal fun json(text: String) = ReceptorJson.parseToJsonElement(text).jsonObject

internal suspend fun ApplicationTestBuilder.signInAndApprove(auth: AuthServer, pendings: List<PendingAuthorization>): String {
    val noFollow = createClient { followRedirects = false }
    val reg = json(noFollow.post("/register") {
        contentType(ContentType.Application.Json)
        setBody("""{"client_name":"Claude Code","redirect_uris":["http://localhost:5555/callback"]}""")
    }.bodyAsText())
    val clientId = reg["client_id"]!!.jsonPrimitive.content
    val verifier = "v".repeat(64)
    val page = noFollow.get("/authorize?response_type=code&client_id=$clientId&redirect_uri=http%3A%2F%2Flocalhost%3A5555%2Fcallback" +
        "&code_challenge=${sha256B64Url(verifier)}&code_challenge_method=S256&state=s1&resource=http%3A%2F%2Flocalhost%2Fmcp")
    assertEquals(200, page.status.value, page.headers[HttpHeaders.Location])
    val pageText = page.bodyAsText()
    assertTrue(pageText.contains("Approve on your phone"))
    val pending = pendings.last()
    assertTrue(pageText.contains(">${pending.match.answer}</p>"))
    assertEquals("Claude Code", pending.clientName)
    auth.decide(pending.id, true)
    val done = noFollow.get("/authorize/wait?id=${pending.id}")
    assertEquals(302, done.status.value)
    val location = done.headers[HttpHeaders.Location]!!
    assertTrue(location.startsWith("http://localhost:5555/callback?code="))
    assertTrue(location.contains("iss=http%3A%2F%2Flocalhost"))
    val code = Regex("code=([^&]+)").find(location)!!.groupValues[1]
    val tokens = json(noFollow.submitForm("/token", parameters {
        append("grant_type", "authorization_code"); append("code", code); append("client_id", clientId)
        append("redirect_uri", "http://localhost:5555/callback"); append("code_verifier", verifier)
    }).bodyAsText())
    assertNull(tokens["scope"])
    return tokens["access_token"]!!.jsonPrimitive.content
}
