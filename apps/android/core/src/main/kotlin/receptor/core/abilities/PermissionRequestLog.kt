package receptor.core.abilities

import kotlinx.serialization.Serializable
import receptor.core.ReceptorJson
import receptor.core.approval.listOpen
import receptor.core.approval.withRequest

sealed interface PermissionRequestDecision {
    data class Ask(val request: PermissionRequest) : PermissionRequestDecision
    data class Waiting(val request: PermissionRequest) : PermissionRequestDecision
    data object Busy : PermissionRequestDecision
    data class Declined(val turnedDown: Set<AbilityId>, val notAsked: Set<AbilityId> = emptySet()) : PermissionRequestDecision
}

@Serializable
data class PermissionRequestLog(val requests: List<PermissionRequest> = emptyList()) {
    fun listOpen(nowMs: Long): List<PermissionRequest> = requests.listOpen(nowMs)

    fun decide(wanted: PermissionRequest, nowMs: Long): PermissionRequestDecision {
        val own = requests.filter { it.connectionId == wanted.connectionId }
        own.firstOrNull { it.isOpen(nowMs) }?.let {
            return if (it.abilities.containsAll(wanted.abilities)) PermissionRequestDecision.Waiting(it) else PermissionRequestDecision.Busy
        }
        val quiet = own.filter { it.isQuieting(nowMs) }
        val turnedDown = quiet.flatMap { it.declined }.toSet()
        val left = wanted.abilities - turnedDown
        if (left.isEmpty() || quiet.any { it.isWhollyDeclined }) return PermissionRequestDecision.Declined(turnedDown, notAsked = left)
        return PermissionRequestDecision.Ask(wanted.copy(abilities = left))
    }

    fun withRequest(request: PermissionRequest, nowMs: Long) = copy(requests = requests.withRequest(request, nowMs))

    fun withAnswer(requestId: String, declined: Set<AbilityId>, atMs: Long) =
        copy(requests = requests.map { if (it.id == requestId) it.copy(declined = declined, answeredAtMs = atMs) else it })

    fun withoutConnection(id: String) = copy(requests = requests.filterNot { it.connectionId == id })

    fun withoutMet(nowMs: Long, canUse: (connectionId: String, AbilityId) -> Boolean) =
        copy(requests = requests.filterNot { request -> request.isOpen(nowMs) && request.abilities.all { canUse(request.connectionId, it) } })

    fun toStored(): String = ReceptorJson.encodeToString(serializer(), this)

    companion object {
        fun parse(stored: String?, recordInputFailure: (String) -> Unit): PermissionRequestLog {
            if (stored == null) return PermissionRequestLog()
            return runCatching { ReceptorJson.decodeFromString(serializer(), stored) }.getOrElse {
                recordInputFailure("Invalid stored permission requests")
                PermissionRequestLog()
            }
        }
    }
}
