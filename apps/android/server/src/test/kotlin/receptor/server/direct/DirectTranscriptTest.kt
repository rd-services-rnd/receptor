package receptor.server.direct

import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import kotlin.test.Test
import kotlin.test.assertEquals
import receptor.core.expected.ExpectedText
import receptor.server.hosted.signInForTest
import receptor.server.http.EndToEndFixture

class DirectTranscriptTest : EndToEndFixture() {
    @Test fun gatewayTokensCannotBeUsedDirectlyEvenWithTheSetHeaders() = app {
        val token = signInForTest(auth, "https://mcp.example.test/mcp")
        val reply = client.post("/mcp") {
            header("Authorization", "Bearer $token")
            header("x-receptor-device-sets", "1")
            header("x-receptor-read-on", "tablet")
            header("X-Forwarded-Host", "mcp.example.test")
            setBody("""{"jsonrpc":"2.0","id":1,"method":"tools/list"}""")
        }
        assertEquals(401, reply.status.value)
    }

    @Test fun directSignInKeepsTheSinglePhoneReplies() = app {
        val token = signIn()
        val transcript = listOf("initialize", "server/discover", "ping", "tools/list").map { method ->
            val reply = client.mcp(token, method)
            "$method\n${reply.status.value} ${reply.bodyAsText()}"
        }
        ExpectedText.requireMatch(this@DirectTranscriptTest, "direct-replies.txt", transcript.joinToString("\n\n", postfix = "\n"))
    }
}
