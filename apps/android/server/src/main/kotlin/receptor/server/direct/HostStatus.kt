package receptor.server.direct

import receptor.core.connection.ListenPort
import receptor.core.connection.RuntimeFailure

data class HostStatus(
    val running: Boolean = false,
    val addresses: List<String> = emptyList(),
    val takenPorts: Set<ListenPort> = emptySet(),
    val error: RuntimeFailure? = null,
)
