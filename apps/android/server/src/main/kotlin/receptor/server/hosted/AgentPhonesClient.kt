package receptor.server.hosted

import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import receptor.core.agents.AdditionTicket
import receptor.core.agents.AgentPhonesCalls
import receptor.core.agents.AgentPhonesReply
import receptor.core.agents.ConnectedAgent
import receptor.core.FailureRecorder

class AgentPhonesClient(private val link: HostedLink, private val gatewayBase: String, private val recordFailure: FailureRecorder) : PhoneAdditions {
    override suspend fun list(): AgentPhonesReply<List<ConnectedAgent>> =
        call(ConnectedAgent::parseList) { bearer -> link.client.get(link.base + AgentPhonesCalls.LIST_PATH) { header(HttpHeaders.Authorization, bearer) } }

    override suspend fun start(agentId: String, replaces: String?): AgentPhonesReply<AdditionTicket> =
        post(AgentPhonesCalls.toStartPath(agentId), AgentPhonesCalls.buildStart(replaces)) { AdditionTicket.parse(it, gatewayBase) }

    override suspend fun finish(agentId: String, ticket: String, location: String): AgentPhonesReply<String> =
        post(AgentPhonesCalls.toFinishPath(agentId), AgentPhonesCalls.buildFinish(ticket, location), AgentPhonesCalls::parseFinish)

    private suspend fun <T> post(path: String, body: JsonObject, parseValue: (JsonObject) -> T?): AgentPhonesReply<T> =
        call(parseValue) { bearer ->
            link.client.post(link.base + path) {
                header(HttpHeaders.Authorization, bearer)
                contentType(ContentType.Application.Json)
                setBody(body.toString())
            }
        }

    private suspend fun <T> call(parseValue: (JsonObject) -> T?, send: suspend (bearer: String) -> HttpResponse): AgentPhonesReply<T> {
        val enrolment = link.findEnrolment() ?: return AgentPhonesReply.Unclear
        return try {
            val response = send(link.bearer(enrolment))
            AgentPhonesReply.parse(response.status.value, response.bodyAsText(), parseValue)
        } catch (c: CancellationException) {
            throw c
        } catch (_: Exception) {
            recordFailure("The connected apps could not be read")
            AgentPhonesReply.Unclear
        }
    }
}
