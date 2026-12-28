package app.receptor.broker

import app.receptor.broker.agents.OwnerPermissions
import receptor.core.auth.Connection
import receptor.core.policy.AgentMode
import receptor.core.policy.AgentRecord
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OwnerPermissionsBrakeTest : SignInFixture() {
    private val connection = Connection(NEW, "client", "Claude", "https://example.com/", "grant", 0, 0)
    private fun pullBackToCareful() {
        val agents = listOf(OwnerPermissions.Agent(connection, records.getValue(NEW)))
        OwnerPermissions.narrowAgents(agents, AgentMode.BRAKE, { error("no agent runs programs") }) { buildWrites().narrowKeepingFiles(AgentMode.BRAKE) }
    }

    @Test fun backToCarefulDropsAFailedMoveUpSoNoRetryMovesTheAgentUp() {
        signIn(AgentMode.TRUSTED)
        assertTrue(setups.canRetry(NEW))

        pullBackToCareful()
        installed[receptor.core.sandbox.SandboxSlot.OFFLINE1] = 10001

        assertFalse(setups.retry(NEW))
        assertEquals(AgentRecord.build(AgentMode.READ_ONLY), records[NEW])
        assertNull(store.find(NEW))
        assertFalse("save" in events)
    }
}
