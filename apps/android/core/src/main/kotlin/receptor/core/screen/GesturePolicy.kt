package receptor.core.screen

enum class GesturePolicy {
    SCREEN, UNLOCK;

    fun allowsDispatch(isApprovalShowing: Boolean, canApprove: () -> Boolean): Boolean =
        this == UNLOCK || !isApprovalShowing || canApprove()

    fun toDurationMs(durationMs: Long): Long = if (this == UNLOCK) durationMs else durationMs.coerceIn(1, MAX_DURATION_MS)

    private companion object {
        const val MAX_DURATION_MS = 60_000L
    }
}
