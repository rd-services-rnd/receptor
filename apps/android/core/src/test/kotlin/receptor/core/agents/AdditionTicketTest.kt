package receptor.core.agents

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class AdditionTicketTest {
    private val query = "client_id=c&redirect_uri=https%3A%2F%2Fclaude.ai%2Fback&response_type=code&code_challenge_method=S256" +
        "&code_challenge=x&state=s&resource=https%3A%2F%2Fmcp.example.com%2Fmcp"

    private fun parse(query: String) = AdditionTicket.parse(
        buildJsonObject {
            put("ticket", "t")
            put("authorizeQuery", query)
            put("expiresAtMs", JsonPrimitive(1L))
        },
        "https://mcp.example.com",
    )

    @Test fun `a sign-in for another address is refused`() {
        assertNotNull(parse(query))
        assertNull(parse(query.replace("mcp.example.com", "elsewhere.example.com")))
    }

    @Test fun `a sign-in with a missing, repeated or unknown part is refused`() {
        assertNull(parse(query.replace("&state=s", "")))
        assertNull(parse("$query&state=again"))
        assertNull(parse("$query&number=12"))
    }

    @Test fun `only an answer with a code was approved`() {
        assertTrue(AgentPhonesCalls.isApproved("https://claude.ai/back?code=abc&state=s"))
        assertFalse(AgentPhonesCalls.isApproved("https://claude.ai/back?error=access_denied&state=s"))
    }
}
