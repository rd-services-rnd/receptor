package receptor.core.problems

import kotlinx.serialization.Serializable
import receptor.core.ReceptorJson
import receptor.core.notifications.NotificationIds

enum class ProblemConcern(val stored: String, val notificationId: Int) {
    PHONE_NOT_LINKED("phone_not_linked", NotificationIds.PHONE_NOT_LINKED),
    CONNECTION_STOPPED("connection_stopped", NotificationIds.CONNECTION_STOPPED),
    AGENT_SIGNED_OUT("agent_signed_out", NotificationIds.AGENT_SIGNED_OUT),
    ANDROID_ACCESS_OFF("android_access_off", NotificationIds.ANDROID_ACCESS_OFF),
    MODULE_BLOCKED("module_blocked", NotificationIds.MODULE_BLOCKED),
    ACTIVITY_CHANGED("activity_changed", NotificationIds.ACTIVITY_CHANGED),
    USAGE_LIMIT("usage_limit", NotificationIds.USAGE_LIMIT),
    ;

    val stopsEveryAgent: Boolean get() = this == PHONE_NOT_LINKED || this == CONNECTION_STOPPED
}

data class OwnerProblem(val concern: ProblemConcern, val subject: String = "")

data class ProblemRecord(val told: Set<OwnerProblem> = emptySet(), val dismissed: Set<OwnerProblem> = emptySet()) {
    fun toStored(): String = ReceptorJson.encodeToString(Stored.serializer(), Stored(told.map(::toEntry), dismissed.map(::toEntry)))

    @Serializable
    private data class Entry(val concern: String, val subject: String = "")

    @Serializable
    private data class Stored(val told: List<Entry> = emptyList(), val dismissed: List<Entry> = emptyList())

    companion object {
        fun parse(stored: String?, recordInputFailure: (String) -> Unit): ProblemRecord {
            if (stored == null) return ProblemRecord()
            val parsed = runCatching { ReceptorJson.decodeFromString(Stored.serializer(), stored) }.getOrElse {
                recordInputFailure("Invalid stored problems")
                return ProblemRecord()
            }
            return ProblemRecord(parsed.told.mapNotNullTo(linkedSetOf(), ::findProblem), parsed.dismissed.mapNotNullTo(linkedSetOf(), ::findProblem))
        }

        private fun toEntry(problem: OwnerProblem) = Entry(problem.concern.stored, problem.subject)

        private fun findProblem(entry: Entry): OwnerProblem? =
            ProblemConcern.entries.firstOrNull { it.stored == entry.concern }?.let { OwnerProblem(it, entry.subject) }
    }
}
