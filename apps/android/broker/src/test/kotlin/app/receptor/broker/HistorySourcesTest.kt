package app.receptor.broker

import app.receptor.broker.connection.startNetworkWatch
import app.receptor.broker.screen.canWatchScreen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.launchIn
import receptor.core.connection.NetworkSignal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HistorySourcesTest {
    @Test fun `an approved provider cannot take a watch while accessibility is off`() {
        assertFalse(canWatchScreen(hasProvider = true, isEnabled = false))
        assertFalse(canWatchScreen(hasProvider = false, isEnabled = true))
        assertTrue(canWatchScreen(hasProvider = true, isEnabled = true))
    }

    @Test fun `local hosting watches the network once even before a hosted link subscribes`() {
        val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
        var starts = 0
        var stops = 0
        try {
            val signals = startNetworkWatch(scope, flow<NetworkSignal> {
                starts++
                try {
                    awaitCancellation()
                } finally {
                    stops++
                }
            })
            assertEquals(1, starts)
            signals.launchIn(scope).cancel()
            assertEquals(1, starts)
            assertEquals(0, stops)
        } finally {
            scope.cancel()
        }
        assertEquals(1, stops)
    }
}
