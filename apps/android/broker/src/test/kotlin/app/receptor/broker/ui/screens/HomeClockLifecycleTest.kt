package app.receptor.broker.ui.screens

import app.receptor.broker.BrokerSourceTree
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HomeClockLifecycleTest {
    private val home = BrokerSourceTree.get("Home.kt").readText()
    private val repeater = BrokerSourceTree.get("RepeatWhileResumed.kt").readText()

    @Test fun `Home ticks only while resumed`() {
        assertTrue("RepeatWhileResumed(SILENT_CARD_RECHECK_MS)" in home)
        assertFalse("while (true)" in home)
    }

    @Test fun `Home rechecks connections and token expiry even without a change event`() {
        assertTrue("remember(tick, resumed, clock) { app.auth.connections() }" in home)
        assertTrue("remember(tick, resumed, clock, conns) { listSignedOutAgentIds(app, conns) }" in home)
    }

    @Test fun `the repeater stops with the lifecycle`() {
        assertTrue("repeatOnLifecycle(Lifecycle.State.RESUMED)" in repeater)
    }
}
