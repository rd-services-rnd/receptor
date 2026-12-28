package receptor.core.connection

import receptor.core.wire.RuntimeHeartbeat
import kotlin.test.Test
import kotlin.test.assertEquals

class HomeLinkStatusTest {
    private val gateway = HostedKind.Gateway("https://mcp.example.test")

    private fun evaluate(
        hostedState: String,
        hostedError: String? = null,
        tracker: HostedLinkTracker = HostedLinkTracker(),
        nowMs: Long = 10_000L,
        isPaused: Boolean = false,
        setupDone: Boolean = true,
        hostedKind: HostedKind = gateway,
        hasAddress: Boolean = true,
    ): HomeLinkStatus {
        val snapshot = tracker.snapshot()
        return HomeLinkStatus.evaluate(
            isPaused = isPaused,
            isSetupDone = setupDone,
            hostedKind = hostedKind,
            hostedState = hostedState,
            hasAddress = hasAddress,
            hostedError = hostedError,
            connectingSinceMs = snapshot.connectingSinceMs,
            lastFailure = snapshot.lastFailure,
            nowMs = nowMs,
        )
    }

    @Test fun `a link the relay says no account owns shows not linked once setup is done and nothing is paused`() {
        assertEquals(HomeLinkStatus.NotLinked, evaluate(RuntimeHeartbeat.HOSTED_NOT_LINKED))
        assertEquals(HomeLinkStatus.Normal, evaluate(RuntimeHeartbeat.HOSTED_NOT_LINKED, isPaused = true))
        assertEquals(HomeLinkStatus.Normal, evaluate(RuntimeHeartbeat.HOSTED_NOT_LINKED, setupDone = false))
    }

    @Test fun `a ready link stays normal`() {
        assertEquals(HomeLinkStatus.Normal, evaluate(RuntimeHeartbeat.HOSTED_ASLEEP))
    }

    @Test fun `a failed link shows down with its failure text`() {
        val tracker = HostedLinkTracker()
        tracker.onReport(RuntimeHeartbeat.HOSTED_FAILED, "Can't find Receptor's servers on this network", nowMs = 1_000L)
        assertEquals(
            HomeLinkStatus.Down("Can't find Receptor's servers on this network"),
            evaluate(RuntimeHeartbeat.HOSTED_FAILED, "Can't find Receptor's servers on this network", tracker),
        )
    }

    @Test fun `a failed link without an error message still shows down`() {
        assertEquals(HomeLinkStatus.Down(null), evaluate(RuntimeHeartbeat.HOSTED_FAILED, hostedError = null))
    }

    @Test fun `connecting within the grace period stays waiting with remaining time`() {
        val tracker = HostedLinkTracker()
        tracker.onReport(RuntimeHeartbeat.HOSTED_CONNECTING, null, nowMs = 1_000L)
        assertEquals(
            HomeLinkStatus.Waiting(HomeLinkStatus.CONNECTING_GRACE_MS - 4_000L),
            evaluate(RuntimeHeartbeat.HOSTED_CONNECTING, tracker = tracker, nowMs = 5_000L),
        )
    }

    @Test fun `connecting longer than the grace period shows connecting`() {
        val tracker = HostedLinkTracker()
        tracker.onReport(RuntimeHeartbeat.HOSTED_CONNECTING, null, nowMs = 1_000L)
        tracker.onReport(RuntimeHeartbeat.HOSTED_CONNECTING, null, nowMs = 8_000L)
        assertEquals(
            HomeLinkStatus.Connecting,
            evaluate(RuntimeHeartbeat.HOSTED_CONNECTING, tracker = tracker, nowMs = 1_000L + HomeLinkStatus.CONNECTING_GRACE_MS),
        )
    }

    @Test fun `retrying after a failure stays down instead of flickering back to on`() {
        val tracker = HostedLinkTracker()
        tracker.onReport(RuntimeHeartbeat.HOSTED_FAILED, "Can't find Receptor's servers on this network", nowMs = 1_000L)
        tracker.onReport(RuntimeHeartbeat.HOSTED_CONNECTING, null, nowMs = 3_000L)
        assertEquals(
            HomeLinkStatus.Down("Can't find Receptor's servers on this network"),
            evaluate(RuntimeHeartbeat.HOSTED_CONNECTING, tracker = tracker, nowMs = 3_500L),
        )
    }

    @Test fun `recovering to ready clears the remembered failure and connecting timer`() {
        val tracker = HostedLinkTracker()
        tracker.onReport(RuntimeHeartbeat.HOSTED_FAILED, "Can't find Receptor's servers on this network", nowMs = 1_000L)
        tracker.onReport(RuntimeHeartbeat.HOSTED_ASLEEP, null, nowMs = 5_000L)
        tracker.onReport(RuntimeHeartbeat.HOSTED_CONNECTING, null, nowMs = 10_000L)
        assertEquals(
            HomeLinkStatus.Waiting(HomeLinkStatus.CONNECTING_GRACE_MS),
            evaluate(RuntimeHeartbeat.HOSTED_CONNECTING, tracker = tracker, nowMs = 10_000L),
        )
    }

    @Test fun `resetting the tracker clears the remembered failure so a fresh restart gets the grace period`() {
        val tracker = HostedLinkTracker()
        tracker.onReport(RuntimeHeartbeat.HOSTED_FAILED, "Can't find Receptor's servers on this network", nowMs = 1_000L)
        tracker.reset()
        tracker.onReport(RuntimeHeartbeat.HOSTED_CONNECTING, null, nowMs = 5_000L)
        assertEquals(
            HomeLinkStatus.Waiting(HomeLinkStatus.CONNECTING_GRACE_MS - 1_000L),
            evaluate(RuntimeHeartbeat.HOSTED_CONNECTING, tracker = tracker, nowMs = 6_000L),
        )
    }

    @Test fun `paused, incomplete setup, and phones without the Receptor address always stay normal`() {
        assertEquals(HomeLinkStatus.Normal, evaluate(RuntimeHeartbeat.HOSTED_FAILED, "Can't find Receptor's servers on this network", isPaused = true))
        assertEquals(HomeLinkStatus.Normal, evaluate(RuntimeHeartbeat.HOSTED_FAILED, "Can't find Receptor's servers on this network", setupDone = false))
        assertEquals(HomeLinkStatus.Normal, evaluate(RuntimeHeartbeat.HOSTED_FAILED, "Can't find Receptor's servers on this network", hostedKind = HostedKind.Off))
        assertEquals(HomeLinkStatus.Normal, evaluate(RuntimeHeartbeat.HOSTED_OFF))
    }

    @Test fun `retrying after a failure without text stays down`() {
        for (error in listOf(null, "", " ")) {
            val tracker = HostedLinkTracker()
            tracker.onReport(RuntimeHeartbeat.HOSTED_FAILED, error, nowMs = 1_000L)
            tracker.onReport(RuntimeHeartbeat.HOSTED_CONNECTING, null, nowMs = 2_000L)
            assertEquals(HomeLinkStatus.Down(null), evaluate(RuntimeHeartbeat.HOSTED_CONNECTING, tracker = tracker))
        }
    }
}
