package app.receptor.broker

import app.receptor.broker.remote.DashboardHealth
import receptor.core.Clock
import receptor.core.audit.AuditAction
import receptor.core.audit.AuditEntry
import receptor.core.audit.ExecAuditDetail
import receptor.core.auth.AuthServer
import receptor.core.auth.Connection
import receptor.core.connection.ConnectionHealth
import receptor.core.connection.ConnectionHealthPage
import receptor.core.connection.PhoneRefusal
import receptor.core.connection.SignInHealth
import receptor.core.connection.SignInState
import receptor.core.policy.AgentMode
import receptor.core.policy.AgentRecord
import receptor.core.wire.BrokerMethod
import receptor.core.wire.BrokerRequest
import kotlinx.serialization.json.JsonObject
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals

class DashboardHealthTest {
    private val zone = ZoneId.of("UTC")
    private val dayStartMs = ZonedDateTime.of(2026, 12, 1, 0, 0, 0, 0, zone).toInstant().toEpochMilli()
    private val nowMs = dayStartMs + 9 * 3600_000L
    private val working = Connection("abcd2345", "rc_claude", "Claude", "https://claude.ai/cb", "rg_1", dayStartMs - 1_000, nowMs - 60_000, signedInAt = dayStartMs - 500, name = "Work laptop")
    private val unfinished = Connection("efgh6789", "rc_other", "Other", "https://other.example/cb", "rg_2", dayStartMs - 500, dayStartMs - 500)
    private val refreshExpiresMs = nowMs + AuthServer.REFRESH_TTL_MS - 60_000
    private val sinceAsked = mutableListOf<Long>()

    private fun call(seq: Long, actor: String, outcome: String) =
        AuditEntry(seq, nowMs - seq, actor, AuditAction.RUNTIME_EXEC.key, "{}", outcome, "", "")

    private val health = DashboardHealth(
        listConnections = { listOf(working, unfinished) },
        findAgent = { if (it == working.id) AgentRecord.build(AgentMode.CAREFUL) else null },
        isPaused = { it == working.id },
        isSignedIn = { it == working.id },
        findRefreshExpiresAt = { if (it == working.id) refreshExpiresMs else null },
        listCallsSince = { since ->
            sinceAsked += since
            listOf(
                call(1, working.id, ExecAuditDetail.STARTED),
                call(2, working.id, ExecAuditDetail.buildExitOutcome(0)),
                call(3, working.id, ExecAuditDetail.buildRefusedOutcome("paused")),
            )
        },
        clock = Clock { nowMs },
        zone = { zone },
    )

    @Test fun `the dashboard's health read is answered by the wire method with nothing to parse`() {
        assertEquals(BrokerRequest.ConnectionHealthRead, BrokerRequest.parse(BrokerMethod.CONNECTION_HEALTH.key, JsonObject(emptyMap())))
    }

    @Test fun `each connection is reported with its mode, pause, sign-in and calls since local midnight`() {
        val page = health.getPage()
        assertEquals(listOf(dayStartMs), sinceAsked)
        assertEquals(
            ConnectionHealthPage(listOf(
                ConnectionHealth(
                    "abcd2345", "Work laptop", "Claude", "careful", isPaused = true, createdMs = working.createdAt, signedInMs = dayStartMs - 500, lastGoodCallMs = nowMs - 60_000,
                    lastRefusal = null, SignInHealth(SignInState.VALID, reason = null, refreshExpiresMs, lastRefreshMs = nowMs - 60_000), callsToday = 2,
                ),
                ConnectionHealth(
                    "efgh6789", "Other", "Other", mode = null, isPaused = false, createdMs = unfinished.createdAt, signedInMs = null, lastGoodCallMs = null,
                    lastRefusal = null, SignInHealth(SignInState.SIGNED_OUT, PhoneRefusal.SIGNIN_UNFINISHED, refreshExpiresMs = null, lastRefreshMs = null), callsToday = 0,
                ),
            )),
            page,
        )
    }
}
