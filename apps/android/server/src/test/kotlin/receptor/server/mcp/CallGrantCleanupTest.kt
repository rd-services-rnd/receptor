package receptor.server.mcp

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import receptor.core.Ids
import receptor.core.mcp.Principal
import receptor.core.mcp.ToolContext
import receptor.core.mcp.jsonObjectOf
import receptor.core.sandbox.SandboxSlot
import receptor.core.wire.CallGrantReply
import receptor.core.wire.CallTarget
import receptor.core.wire.ExecMode
import receptor.shell.FrontHomes
import receptor.server.egress.EgressPolicyClient
import receptor.server.egress.EgressTracker
import receptor.server.files.JvmImageCodec
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class CallGrantCleanupTest {
    private val ended = mutableListOf<String>()
    private val ids = Ids({}, { 0 })
    private val home = File(".")
    private val grants = object : CallGrantIssuer {
        override suspend fun createCallGrant(principal: Principal, lifetimeMs: Long) =
            CallGrantReply.Granted("grant", CallTarget.Sandbox(SandboxSlot.OFFLINE1))

        override suspend fun extendCallGrant(grant: String, lifetimeMs: Long) = error("Unexpected extension")

        override suspend fun deleteCallGrant(grant: String) {
            ended += grant
        }
    }
    private val context = ToolContext(Principal("connection", "client", "Client", "oauth", ExecMode.SHELL), null) {}

    @Test fun auditFailureEndsTheForegroundGrant() = runTest {
        val tracker = EgressTracker(EgressPolicyClient.Closed, { error(it) })
        val tools = ReceptorTools(ReceptorProcessRunner(), ToolAudit { _, _, _, _ -> error("Audit failed") }, grants, JvmImageCodec,
            frontHomes = FrontHomes(home), ids = ids, egress = tracker, recordInputFailure = { error(it) })
        assertFailsWith<IllegalStateException> { tools.call("exec", jsonObjectOf("cmd" to "true"), context) }
        assertEquals(listOf("grant"), ended)
        assertEquals(null, tracker.currentCall(SandboxSlot.OFFLINE1))
    }

    @Test fun auditCancellationEndsTheBackgroundGrant() = runTest {
        val tools = ReceptorTools(ReceptorProcessRunner(), ToolAudit { _, _, _, _ -> awaitCancellation() }, grants, JvmImageCodec,
            scope = backgroundScope, frontHomes = FrontHomes(home), ids = ids, recordInputFailure = { error(it) })
        assertEquals(null, withTimeoutOrNull(10) { tools.call("exec", jsonObjectOf("cmd" to "true", "background" to true), context) })
        assertEquals(listOf("grant"), ended)
    }
}
