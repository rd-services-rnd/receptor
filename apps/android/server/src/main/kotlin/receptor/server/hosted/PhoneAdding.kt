package receptor.server.hosted

import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject
import receptor.core.Clock
import receptor.core.agents.AdditionProgress.Problem
import receptor.core.agents.AdditionTicket
import receptor.core.agents.AgentPhonesCalls
import receptor.core.agents.AgentPhonesReply
import receptor.core.agents.ConnectedAgent
import receptor.core.agents.PhoneAddition
import receptor.core.auth.AuthServer
import receptor.core.auth.Connection
import receptor.core.auth.SignInSource
import receptor.server.http.authorizeWithMetadata

private const val FINISH_RETRY_MS = 2_000L

class PhoneAdding(
    private val client: PhoneAdditions,
    private val auth: AuthServer,
    private val clock: Clock,
    private val fetchClientMetadata: suspend (url: String) -> JsonObject?,
) {
    sealed interface Outcome {
        data class Added(val connection: Connection?) : Outcome
        data class Unanswered(val pendingId: String) : Outcome
        data object Unsupported : Outcome
        data class Failed(val problem: Problem, val unfinished: Connection? = null) : Outcome
    }

    suspend fun add(agent: ConnectedAgent, addition: PhoneAddition): Outcome {
        val ticket = when (val started = client.start(agent.id, addition.replaces?.device)) {
            is AgentPhonesReply.Answered -> started.value
            AgentPhonesReply.Unsupported -> return Outcome.Unsupported
            else -> return Outcome.Failed(Problem.find(started))
        }
        val asked = auth.authorizeWithMetadata(ticket.authorizeParams, ticket.base, SignInSource.ofOwner(addition), fetchClientMetadata)
        val pendingId = asked.pendingId ?: return Outcome.Failed(Problem.NOT_REACHED)
        val location = awaitApproval(pendingId, ticket.base) ?: return Outcome.Unanswered(pendingId)
        val finished = finish(agent, ticket, location)
        val approved = auth.findApproved(pendingId)
        if (finished is AgentPhonesReply.Answered) return Outcome.Added(approved)
        return when (checkIsAdded(agent)) {
            true -> Outcome.Added(approved)
            false -> Outcome.Failed(Problem.find(finished), unfinished = approved)
            null -> Outcome.Failed(Problem.NOT_REACHED)
        }
    }

    private suspend fun awaitApproval(pendingId: String, issuer: String): String? {
        while (true) {
            val reply = auth.poll(pendingId, issuer)
            if (reply.pendingId == null) return reply.redirect?.takeIf(AgentPhonesCalls::isApproved)
        }
    }

    private suspend fun finish(agent: ConnectedAgent, ticket: AdditionTicket, location: String): AgentPhonesReply<String> {
        while (true) {
            val reply = client.finish(agent.id, ticket.ticket, location)
            val isWorthRetrying = reply is AgentPhonesReply.Refused && reply.reason.keepsTicket
            if (!isWorthRetrying || clock.now() + FINISH_RETRY_MS >= ticket.expiresAtMs) return reply
            delay(FINISH_RETRY_MS)
        }
    }

    private suspend fun checkIsAdded(agent: ConnectedAgent): Boolean? =
        (client.list() as? AgentPhonesReply.Answered)?.value?.any { it.id == agent.id && it.hasThisPhone }
}
