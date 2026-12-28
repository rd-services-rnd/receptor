package receptor.server.mcp

import receptor.core.mcp.Principal
import receptor.core.wire.CallGrantReply

interface CallGrantIssuer {
    suspend fun createCallGrant(principal: Principal, lifetimeMs: Long): CallGrantReply

    suspend fun extendCallGrant(grant: String, lifetimeMs: Long)

    suspend fun deleteCallGrant(grant: String)
}
