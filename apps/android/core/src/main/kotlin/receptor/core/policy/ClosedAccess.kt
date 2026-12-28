package receptor.core.policy

object ClosedAccess {
    fun findReason(isPaused: Boolean, hasOwnerOpened: Boolean, owner: String): String? = when {
        isPaused -> "$owner paused Receptor on the phone"
        !hasOwnerOpened -> "Receptor hasn't been set up on the phone yet"
        else -> null
    }
}
