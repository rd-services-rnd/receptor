package receptor.core.audit

import receptor.core.wire.BrokerRequest

object RuntimeReportActor {
    const val UNATTRIBUTED = "runtime"

    fun resolveActor(
        request: BrokerRequest,
        findConnectionIdForGrant: (String) -> String?,
        findConnectionIdForLink: (String) -> String?,
    ): String = when (request) {
        is BrokerRequest.Audit -> request.grant?.let(findConnectionIdForGrant)
        is BrokerRequest.Uploaded -> findConnectionIdForLink(request.token)
        else -> null
    } ?: UNATTRIBUTED
}
