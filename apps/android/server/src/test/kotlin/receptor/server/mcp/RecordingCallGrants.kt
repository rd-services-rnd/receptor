package receptor.server.mcp

import receptor.core.mcp.Principal
import receptor.core.sandbox.SandboxSlot
import receptor.core.wire.CallGrantReply
import receptor.core.wire.CallTarget
import receptor.core.wire.ExecMode
import java.util.concurrent.CopyOnWriteArrayList

class RecordingCallGrants(private val slot: SandboxSlot = SandboxSlot.OFFLINE1) : CallGrantIssuer {
    val created = CopyOnWriteArrayList<Pair<String, Long>>()
    val extended = CopyOnWriteArrayList<Pair<String, Long>>()
    val deleted = CopyOnWriteArrayList<String>()
    @Volatile var refusal: CallGrantReply.Refused? = null

    override suspend fun createCallGrant(principal: Principal, lifetimeMs: Long): CallGrantReply = synchronized(this) {
        refusal?.let { return it }
        val grant = "rc_call${created.size + 1}"
        created += grant to lifetimeMs
        CallGrantReply.Granted(grant, if (principal.execMode == ExecMode.SHELL) CallTarget.Sandbox(slot) else CallTarget.Receptor)
    }

    override suspend fun extendCallGrant(grant: String, lifetimeMs: Long) {
        extended += grant to lifetimeMs
    }

    override suspend fun deleteCallGrant(grant: String) {
        deleted += grant
    }
}
