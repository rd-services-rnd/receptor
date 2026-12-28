package receptor.server.hosted

import receptor.core.ReceptorJson
import receptor.core.audit.ActivityCursor
import receptor.core.audit.ActivityPage
import receptor.core.audit.ActivityPageRequest
import receptor.core.remote.ConnectionRef
import receptor.core.remote.RelayPhoneId
import receptor.core.remote.RemoteNarrowing
import kotlin.test.Test
import kotlin.test.assertEquals

class GatewayDashboardRoutesTest : GatewayLinkFixture() {
    @Test fun `the dashboard's Activity read is answered with the broker's page and is never cached`() = gateway {
        toPhone.send(frame(id(50), "GET", "/activity?before=10&limit=2"))
        val reply = awaitReply(id(50))
        assertEquals(200, reply.status)
        assertEquals("no-store", reply.headers.text("cache-control"))
        assertEquals(listOf(ActivityPageRequest(ActivityCursor.Before(10), 2)), activityReads)
        assertEquals(activityPage, ReceptorJson.decodeFromString(ActivityPage.serializer(), reply.body))
    }

    @Test fun `an Activity read the phone can't parse is refused before the broker is asked`() = gateway {
        toPhone.send(frame(id(51), "GET", "/activity?limit=5000"))
        assertEquals(400, awaitReply(id(51)).status)
        toPhone.send(frame(id(52), "GET", "/activity?before=abc"))
        assertEquals(400, awaitReply(id(52)).status)
        toPhone.send(frame(id(53), "POST", "/activity"))
        assertEquals(404, awaitReply(id(53)).status)
        assertEquals(emptyList(), activityReads)
    }

    @Test fun `a narrowing from the relay reaches the broker with the phone's own enrolled id and is never cached`() = gateway {
        val signature = "A".repeat(85) + "Q"
        val body = """{"seq":1763337600123,"kind":"revoke","ref":"abcd2345","signature":"$signature"}"""
        toPhone.send(frame(id(60), "POST", "/narrow", mapOf("content-type" to "application/json"), body))
        val reply = awaitReply(id(60))
        assertEquals(200, reply.status)
        assertEquals("no-store", reply.headers.text("cache-control"))
        assertEquals("""{"result":"applied"}""", reply.body)
        val request = narrowings.single()
        assertEquals(RelayPhoneId.parse(enrolment.id), request.phoneId)
        assertEquals(1763337600123, request.signed.seq)
        assertEquals(RemoteNarrowing.RevokeConnection(ConnectionRef.parse("abcd2345")), request.signed.narrowing)
    }

    @Test fun `a narrowing the phone can't read, or one that would widen, is refused before the broker is asked`() = gateway {
        val signature = "A".repeat(85) + "Q"
        val bodies = listOf(
            "", "[]", "not json",
            """{"seq":5,"kind":"resume","ref":"","signature":"$signature"}""",
            """{"seq":5,"kind":"pause","ref":"","signature":"$signature","phone":"ba9876543210"}""",
            """{"seq":"5","kind":"pause","ref":"","signature":"$signature"}""",
        )
        bodies.forEachIndexed { i, body ->
            toPhone.send(frame(id(61 + i), "POST", "/narrow", mapOf("content-type" to "application/json"), body))
            assertEquals(400, awaitReply(id(61 + i)).status, body)
        }
        toPhone.send(frame(id(70), "POST", "/narrow", body = "x".repeat(5_000)))
        assertEquals(413, awaitReply(id(70)).status)
        toPhone.send(frame(id(71), "GET", "/narrow"))
        assertEquals(404, awaitReply(id(71)).status)
        assertEquals(emptyList(), narrowings)
    }
}
