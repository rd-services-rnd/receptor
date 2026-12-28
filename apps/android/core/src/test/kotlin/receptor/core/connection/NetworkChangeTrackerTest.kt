package receptor.core.connection

import kotlin.test.Test
import kotlin.test.assertEquals

class NetworkChangeTrackerTest {
    @Test fun `the first available network asks to retry any waiting backoff without dropping an open link`() {
        val tracker = NetworkChangeTracker()
        assertEquals(NetworkSignal.RETRY, tracker.onAvailable(10L))
        assertEquals(NetworkSignal.NONE, tracker.onAvailable(10L))
    }

    @Test fun `switching to a different default network asks to reconnect`() {
        val tracker = NetworkChangeTracker()
        assertEquals(NetworkSignal.RETRY, tracker.onAvailable(10L))
        assertEquals(NetworkSignal.RECONNECT, tracker.onAvailable(20L))
    }

    @Test fun `losing the network and getting one back asks to reconnect`() {
        val tracker = NetworkChangeTracker()
        assertEquals(NetworkSignal.RETRY, tracker.onAvailable(10L))
        assertEquals(NetworkSignal.NONE, tracker.onLost(10L))
        assertEquals(NetworkSignal.RECONNECT, tracker.onAvailable(10L))
    }

    @Test fun `a late loss for an older network does not clear the current one`() {
        val tracker = NetworkChangeTracker()
        assertEquals(NetworkSignal.RETRY, tracker.onAvailable(10L))
        assertEquals(NetworkSignal.RECONNECT, tracker.onAvailable(20L))
        assertEquals(NetworkSignal.NONE, tracker.onLost(10L))
        assertEquals(NetworkSignal.NONE, tracker.onAvailable(20L))
    }

    @Test fun `becoming validated on the current network asks to retry once, ignoring routine capability updates`() {
        val tracker = NetworkChangeTracker()
        assertEquals(NetworkSignal.RETRY, tracker.onAvailable(10L))
        assertEquals(NetworkSignal.NONE, tracker.onCapabilitiesChanged(10L, isNowValidated = false))
        assertEquals(NetworkSignal.RETRY, tracker.onCapabilitiesChanged(10L, isNowValidated = true))
        assertEquals(NetworkSignal.NONE, tracker.onCapabilitiesChanged(10L, isNowValidated = true))
    }

    @Test fun `losing validation and regaining it on the same network asks to retry again`() {
        val tracker = NetworkChangeTracker()
        assertEquals(NetworkSignal.RETRY, tracker.onAvailable(10L))
        assertEquals(NetworkSignal.RETRY, tracker.onCapabilitiesChanged(10L, isNowValidated = true))
        assertEquals(NetworkSignal.NONE, tracker.onCapabilitiesChanged(10L, isNowValidated = false))
        assertEquals(NetworkSignal.RETRY, tracker.onCapabilitiesChanged(10L, isNowValidated = true))
    }

    @Test fun `capabilities arriving for a different network before onAvailable triggers a reconnect`() {
        val tracker = NetworkChangeTracker()
        assertEquals(NetworkSignal.RETRY, tracker.onAvailable(10L))
        assertEquals(NetworkSignal.RECONNECT, tracker.onCapabilitiesChanged(20L, isNowValidated = true))
        assertEquals(NetworkSignal.NONE, tracker.onAvailable(20L))
    }
}
