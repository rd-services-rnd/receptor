package receptor.core.policy

sealed interface PausedBy {
    data object OwnerHere : PausedBy
    data class OwnerFrom(val place: String) : PausedBy

    companion object {
        const val HERE = "Receptor"
        const val DASHBOARD = "your dashboard"

        fun find(isPaused: Boolean, storedFrom: String?): PausedBy? = if (isPaused) toPausedBy(storedFrom) else null

        fun toPausedBy(storedFrom: String?): PausedBy =
            if (storedFrom == null || storedFrom == HERE) OwnerHere else OwnerFrom(storedFrom)
    }
}
