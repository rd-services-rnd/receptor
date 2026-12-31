package app.receptor.broker

import app.receptor.broker.connection.AgentPhones
import kotlinx.serialization.json.JsonObject
import receptor.core.agents.AdditionTicket
import receptor.core.agents.AgentPhonesReply
import receptor.core.agents.ConnectedAgent
import receptor.server.hosted.PhoneAdditions

internal fun replaceField(owner: Any, name: String, value: Any) =
    owner.javaClass.getDeclaredField(name).apply { isAccessible = true }.set(owner, value)

internal fun replaceAgentPhones(app: BrokerApp, additions: PhoneAdditions, metadata: JsonObject = JsonObject(emptyMap())) =
    replaceField(app.shell, "agentPhones", AgentPhones(app, fetchMetadata = { metadata }) { additions })

internal object NoConnectedAgents : PhoneAdditions {
    override suspend fun list(): AgentPhonesReply<List<ConnectedAgent>> = AgentPhonesReply.Answered(emptyList())

    override suspend fun start(agentId: String, replaces: String?): AgentPhonesReply<AdditionTicket> = error("Nothing to add to")

    override suspend fun finish(agentId: String, ticket: String, location: String): AgentPhonesReply<String> = error("Nothing to add to")
}
