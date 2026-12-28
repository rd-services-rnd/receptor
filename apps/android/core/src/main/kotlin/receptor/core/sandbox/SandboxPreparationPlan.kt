package receptor.core.sandbox

object SandboxPreparationPlan {
    sealed interface AccessDecision {
        data object Ready : AccessDecision
        data object WipeAndPrepare : AccessDecision
        data object RefuseUntracked : AccessDecision
        data object RefuseUidMismatch : AccessDecision
    }

    sealed interface MoveDecision {
        data class Proceed(val copyFromSource: Boolean) : MoveDecision
        data object RefuseUntracked : MoveDecision
        data object RefuseUidMismatch : MoveDecision
    }

    fun decideAccess(
        isTracked: Boolean,
        assignment: SandboxAssignment,
        installedUid: Int?,
        preparedId: String?,
    ): AccessDecision {
        if (!isTracked) return AccessDecision.RefuseUntracked
        if (installedUid == null || installedUid != assignment.uid) return AccessDecision.RefuseUidMismatch
        return if (preparedId == assignment.id) AccessDecision.Ready else AccessDecision.WipeAndPrepare
    }

    fun decideMove(
        isTracked: Boolean,
        from: SandboxAssignment,
        to: SandboxAssignment,
        installedUids: Map<SandboxSlot, Int>,
        fromPreparedId: String?,
    ): MoveDecision {
        if (!isTracked) return MoveDecision.RefuseUntracked
        if (installedUids[from.slot] != from.uid || installedUids[to.slot] != to.uid) return MoveDecision.RefuseUidMismatch
        return MoveDecision.Proceed(copyFromSource = fromPreparedId == from.id)
    }
}
