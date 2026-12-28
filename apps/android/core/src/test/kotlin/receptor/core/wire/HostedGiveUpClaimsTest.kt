package receptor.core.wire

import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class HostedGiveUpClaimsTest {
    private val request = "AbCdEfGhIjKlMnOpQrSt_-"
    @Volatile private var ask: HostedGiveUpAsk? = HostedGiveUpAsk(request, 1_000)
    @Volatile private var seenAtMs: Long? = null

    private fun buildClaims(findAsk: () -> HostedGiveUpAsk? = { ask }) =
        HostedGiveUpClaims(findAsk, { seenAtMs }, { seenAtMs = it }, { ask = null })

    private fun report(result: HostedGiveUpReport.Result, by: String? = request) = HostedGiveUpReport(7, by, result)

    @Test fun `two heartbeats that carry the same removal at once claim it once`() {
        val bothReading = CountDownLatch(2)
        val claims = buildClaims {
            ask.also {
                bothReading.countDown()
                bothReading.await(300, TimeUnit.MILLISECONDS)
            }
        }
        val heartbeats = Executors.newFixedThreadPool(2)
        try {
            val claim = Callable { claims.claimOnce(report(HostedGiveUpReport.Result.DONE)) }
            val decisions = heartbeats.invokeAll(listOf(claim, claim)).map { it.get() }
            assertEquals(setOf(HostedGiveUpDecision.OwnerGaveUp(7), HostedGiveUpDecision.Unchanged), decisions.toSet())
        } finally {
            heartbeats.shutdownNow()
        }
    }

    @Test fun `a finished or failed request of the owner's ends the ask`() {
        for (result in HostedGiveUpReport.Result.entries) {
            ask = HostedGiveUpAsk(request, 1_000)
            seenAtMs = null
            buildClaims().claimOnce(report(result))
            assertNull(ask, result.key)
            assertEquals(7, seenAtMs, result.key)
        }
    }

    @Test fun `a removal the owner didn't ask for keeps the ask that is waiting`() {
        assertEquals(HostedGiveUpDecision.GivenUpWithoutOwner(7), buildClaims().claimOnce(report(HostedGiveUpReport.Result.DONE, by = null)))
        assertEquals(HostedGiveUpAsk(request, 1_000), ask)
        assertEquals(7, seenAtMs)
    }
}
