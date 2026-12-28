package receptor.core.connection

import receptor.core.audit.AuditAction
import receptor.core.audit.AuditEntry
import receptor.core.audit.ExecAuditDetail
import receptor.core.auth.Connection
import receptor.core.policy.AgentMode
import receptor.core.policy.AgentRecord
import receptor.core.policy.ModeChoice
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals

class ConnectionHealthPageTest {
    private val signedIn = SignInHealth(SignInState.VALID, reason = null, refreshExpiresMs = 9_000_000, lastRefreshMs = null)
    private val claude = Connection("abcd2345", "rc_claude", "Claude", "https://claude.ai/cb", "rg_1", 1_000, 60_000, signedInAt = 1_500, name = "Work laptop")
    private val unnamed = Connection("efgh6789", "https://client.example/meta.json", "https://client.example/meta.json", "https://client.example/cb", "rg_2", 2_000, 2_000)

    private fun call(seq: Long, actor: String, ts: Long) =
        AuditEntry(seq, ts, actor, AuditAction.RUNTIME_EXEC.key, "{}", ExecAuditDetail.STARTED, "", "")

    @Test fun `each connection is reported from the phone's own records`() {
        val page = ConnectionHealthPage.build(
            listOf(
                ConnectionHealth.Facts(claude, AgentRecord.build(AgentMode.TRUSTED), isPaused = true, signedIn),
                ConnectionHealth.Facts(unnamed, agent = null, isPaused = false, signedIn),
            ),
            callsSinceDayStart = listOf(call(1, "abcd2345", 10_000), call(2, "abcd2345", 11_000), call(3, "gone", 11_000)),
            dayStartMs = 10_000,
        )
        assertEquals(
            ConnectionHealthPage(listOf(
                ConnectionHealth("abcd2345", "Work laptop", "Claude", "trusted", isPaused = true, createdMs = 1_000, signedInMs = 1_500, lastGoodCallMs = 60_000, lastRefusal = null, signedIn, callsToday = 2),
                ConnectionHealth("efgh6789", unnamed.clientId, client = null, mode = null, isPaused = false, createdMs = 2_000, signedInMs = null, lastGoodCallMs = null, lastRefusal = null, signedIn, callsToday = 0),
            )),
            page,
        )
    }

    @Test fun `an agent whose settings match no mode it chose is reported as custom`() {
        val record = AgentRecord(ModeChoice.Custom, AgentMode.CAREFUL.settings.copy(canUseAnyApp = true))
        val page = ConnectionHealthPage.build(listOf(ConnectionHealth.Facts(claude, record, isPaused = false, signedIn)), emptyList(), dayStartMs = 0)
        assertEquals(ModeChoice.CUSTOM_KEY, page.connections.single().mode)
    }

    @Test fun `the page reads back exactly as it was written`() {
        val refusal = ConnectionHealth("abcd2345", "Claude", null, null, false, 1, 2, null, ConnectionRefusal(5, PhoneRefusal.AGENT_PAUSED), signedIn, 0)
        val page = ConnectionHealthPage(listOf(refusal))
        assertEquals(page, ConnectionHealthPage.parse(page.toJson()))
    }

    @Test fun `the day starts at local midnight in the phone's time zone`() {
        val zone = ZoneId.of("Europe/Berlin")
        val afternoon = ZonedDateTime.of(2026, 12, 1, 15, 30, 0, 0, zone)
        assertEquals(afternoon.toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli(), ConnectionHealthPage.toDayStartMs(afternoon.toInstant().toEpochMilli(), zone))
        val justAfterMidnight = ZonedDateTime.of(2026, 12, 2, 0, 0, 1, 0, zone)
        assertEquals(justAfterMidnight.toInstant().toEpochMilli() - 1_000, ConnectionHealthPage.toDayStartMs(justAfterMidnight.toInstant().toEpochMilli(), zone))
    }
}
