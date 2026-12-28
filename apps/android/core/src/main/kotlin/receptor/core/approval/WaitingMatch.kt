package receptor.core.approval

data class WaitingRequest(val connectionId: String, val callId: String)

object WaitingMatch {
    fun isWaiting(
        requests: Iterable<WaitingRequest>,
        connectionId: String,
        callId: String? = null,
    ): Boolean = requests.any { request ->
        request.connectionId == connectionId &&
            (callId.isNullOrEmpty() || request.callId.isEmpty() || request.callId == callId)
    }
}
