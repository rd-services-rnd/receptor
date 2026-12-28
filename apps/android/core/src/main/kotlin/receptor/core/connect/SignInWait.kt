package receptor.core.connect

object SignInWait {
    fun <T> findPending(requests: Iterable<T>, isSignIn: (T) -> Boolean): T? =
        requests.firstOrNull(isSignIn)

    fun shouldAutoOpen(
        requestId: String?,
        isPreviewBeneath: Boolean,
        isResumed: Boolean,
        isKeyguardLocked: Boolean,
        openedIds: Set<String>,
    ): Boolean =
        requestId != null &&
            !isPreviewBeneath &&
            isResumed &&
            !isKeyguardLocked &&
            requestId !in openedIds
}
