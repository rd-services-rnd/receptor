package receptor.server.egress

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import receptor.core.net.SitePattern
import receptor.core.sandbox.SandboxSlot
import receptor.core.wire.EgressAskOutcome
import java.util.concurrent.ConcurrentHashMap

internal class PendingSiteAsks {
    private data class Site(val slot: SandboxSlot, val pattern: String)

    private val asks = ConcurrentHashMap<Site, CompletableDeferred<EgressAskOutcome>>()
    private val places = ConcurrentHashMap<SandboxSlot, Semaphore>()

    suspend fun askOncePerSite(slot: SandboxSlot, pattern: SitePattern, ask: suspend () -> EgressAskOutcome): EgressAskOutcome {
        val site = Site(slot, pattern.canonical)
        val mine = CompletableDeferred<EgressAskOutcome>()
        asks.putIfAbsent(site, mine)?.let { return it.await() }
        return try {
            places.computeIfAbsent(slot) { Semaphore(MAX_OPEN_PER_SLOT) }.withPermit { ask() }.also(mine::complete)
        } finally {
            asks.remove(site, mine)
            mine.complete(EgressAskOutcome.UNAVAILABLE)
        }
    }

    companion object {
        const val MAX_OPEN_PER_SLOT = 2
    }
}
