package receptor.server.hosted

import receptor.core.agents.AdditionTicket
import receptor.core.agents.AgentPhonesReply
import receptor.core.agents.ConnectedAgent

interface PhoneAdditions {
    suspend fun list(): AgentPhonesReply<List<ConnectedAgent>>

    suspend fun start(agentId: String, replaces: String?): AgentPhonesReply<AdditionTicket>

    suspend fun finish(agentId: String, ticket: String, location: String): AgentPhonesReply<String>
}
