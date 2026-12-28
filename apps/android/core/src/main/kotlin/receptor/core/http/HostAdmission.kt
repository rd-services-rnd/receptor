package receptor.core.http

import receptor.core.wire.TrafficPath

sealed interface HostAdmission {
    data class Admitted(val base: String, val path: TrafficPath) : HostAdmission
    data object Refused : HostAdmission
}
