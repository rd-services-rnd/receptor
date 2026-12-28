package receptor.server.hosted

import receptor.core.FailureRecorder
import receptor.core.remote.RelayPhoneId

sealed interface EnrolledPhone {
    data class Known(val id: RelayPhoneId) : EnrolledPhone

    data object Unreadable : EnrolledPhone

    companion object {
        fun parse(id: String, recordFailure: FailureRecorder): EnrolledPhone = try {
            Known(RelayPhoneId.parse(id))
        } catch (_: IllegalArgumentException) {
            recordFailure("Hosted enrolment id unreadable")
            Unreadable
        }
    }
}
