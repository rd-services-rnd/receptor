package receptor.server.hosted

import receptor.core.wire.RuntimeHeartbeat
import kotlin.test.Test
import kotlin.test.assertEquals

class HostedHeartbeatStateTest {
    @Test fun `each state of the hosted link is reported to the broker by its heartbeat word`() {
        val cases = mapOf(
            HostedLink.State.Off to RuntimeHeartbeat.HOSTED_OFF,
            HostedLink.State.Connecting to RuntimeHeartbeat.HOSTED_CONNECTING,
            HostedLink.State.Asleep("h.example.test", isLinked = true) to RuntimeHeartbeat.HOSTED_ASLEEP,
            HostedLink.State.Failed("boom") to RuntimeHeartbeat.HOSTED_FAILED,
            HostedLink.State.GivenUp to RuntimeHeartbeat.HOSTED_GIVEN_UP,
        )
        for ((state, word) in cases) assertEquals(word, state.toHeartbeatState(), state.toString())
    }

    @Test fun `an open address the relay says no account owns is reported as not linked`() {
        assertEquals("not-linked", HostedLink.State.Asleep("h.example.test", isLinked = false).toHeartbeatState())
    }
}
