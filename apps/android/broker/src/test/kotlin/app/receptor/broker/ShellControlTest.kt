package app.receptor.broker

import app.receptor.broker.connection.ShellHostedAddress
import app.receptor.broker.remote.LinkCodeState
import app.receptor.broker.remote.LinkCodeTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.jsonObject
import receptor.core.Clock
import receptor.core.ReceptorJson
import receptor.core.gateway.GatewayAccount
import receptor.core.gateway.GatewayLinkCode
import receptor.core.gateway.GatewayLinkCodePending
import receptor.core.wire.HostedGiveUpAsk
import receptor.core.wire.RuntimeHeartbeat
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ShellControlTest {
    @Test fun `give-up wipes gateway sign-in only when starting Receptor Code succeeds`() {
        val ask = HostedGiveUpAsk("AbCdEfGhIjKlMnOpQrSt_-", 1_000L)
        val savedAsks = mutableListOf<HostedGiveUpAsk?>()
        var wiped = 0
        var startFailures = 0
        var changes = 0

        ShellHostedAddress.runHostedGiveUpRequest(
            ask = ask,
            saveAsk = savedAsks::add,
            wipeSignIn = { wiped++ },
            startService = { false },
            onStartFailed = { startFailures++ },
            notifyChanged = { changes++ },
        )
        assertEquals(listOf(ask, null), savedAsks)
        assertEquals(0, wiped)
        assertEquals(1, startFailures)
        assertEquals(1, changes)

        savedAsks.clear()
        ShellHostedAddress.runHostedGiveUpRequest(
            ask = ask,
            saveAsk = savedAsks::add,
            wipeSignIn = { wiped++ },
            startService = { true },
            onStartFailed = { startFailures++ },
            notifyChanged = { changes++ },
        )
        assertEquals(listOf<HostedGiveUpAsk?>(ask), savedAsks)
        assertEquals(1, wiped)
        assertEquals(1, startFailures)
        assertEquals(2, changes)
    }

    @Test fun `reported hosted URL persists only when non-blank and changed`() {
        val saved = mutableListOf<String>()
        ShellHostedAddress.persistHostedUrlIfPresent(null, "", saved::add)
        ShellHostedAddress.persistHostedUrlIfPresent(" ", "", saved::add)
        ShellHostedAddress.persistHostedUrlIfPresent("https://mcp.example.test/mcp", "https://mcp.example.test/mcp", saved::add)
        ShellHostedAddress.persistHostedUrlIfPresent("https://mcp.example.test/mcp", "", saved::add)
        assertEquals(listOf("https://mcp.example.test/mcp"), saved)
    }

    @Test fun `the reported account is saved when it changes, kept when it is not reported and cleared when no account owns the phone`() {
        val first = GatewayAccount.parse("first@example.com")
        fun listSaves(report: String, saved: GatewayAccount?): List<GatewayAccount?> {
            val saves = mutableListOf<GatewayAccount?>()
            ShellHostedAddress.persistAccountIfChanged(RuntimeHeartbeat.parse(ReceptorJson.parseToJsonElement(report).jsonObject), saved, saves::add)
            return saves
        }
        val named = """{"hosted_state":"asleep","hosted_account":"first@example.com"}"""
        assertEquals(listOf(first), listSaves(named, saved = null))
        assertEquals(listOf(first), listSaves(named, saved = GatewayAccount.parse("second@example.com")))
        assertEquals(emptyList(), listSaves(named, saved = first))
        assertEquals(emptyList(), listSaves("""{"hosted_state":"asleep"}""", saved = first))
        for (unowned in listOf(RuntimeHeartbeat.HOSTED_NOT_LINKED, RuntimeHeartbeat.HOSTED_GIVEN_UP)) {
            assertEquals(listOf<GatewayAccount?>(null), listSaves("""{"hosted_state":"$unowned"}""", saved = first), unowned)
            assertEquals(emptyList(), listSaves("""{"hosted_state":"$unowned"}""", saved = null), unowned)
        }
    }

    @Test fun `link code tracker recovers when service fails to start, times out, or runtime restarts`() {
        var nowMs = 1_000L
        var changes = 0
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val tracker = LinkCodeTracker(Clock { nowMs }, scope) { changes++ }

            tracker.request("inst1") { false }
            assertEquals(LinkCodeState.Answered(GatewayLinkCode.Failed, 1_000L), tracker.current())
            assertTrue(changes > 0)

            changes = 0
            tracker.request("inst1") { true }
            assertEquals(LinkCodeState.Asking, tracker.current())
            nowMs = 1_000L + GatewayLinkCodePending.TIMEOUT_MS
            assertEquals(LinkCodeState.Answered(GatewayLinkCode.Failed, nowMs), tracker.current())
            assertEquals(2, changes)

            changes = 0
            tracker.request("inst1") { true }
            assertEquals(LinkCodeState.Asking, tracker.current())
            tracker.onHeartbeat("inst2", startError = null)
            assertEquals(LinkCodeState.Answered(GatewayLinkCode.Failed, nowMs), tracker.current())
            assertEquals(2, changes)

            tracker.request("inst2") { true }
            tracker.onStop()
            assertEquals(LinkCodeState.Answered(GatewayLinkCode.Failed, nowMs), tracker.current())

            tracker.request("inst2") { true }
            val issued = GatewayLinkCode.Issued("ABCD-EFGH-JKLM", 300L)
            tracker.answer(issued)
            assertEquals(LinkCodeState.Answered(issued, nowMs), tracker.current())
        } finally {
            scope.cancel()
        }
    }
}
