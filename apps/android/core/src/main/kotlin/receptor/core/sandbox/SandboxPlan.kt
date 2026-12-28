package receptor.core.sandbox

import receptor.core.policy.CodeAccess

sealed interface SandboxPlan {
    data object NotNeeded : SandboxPlan

    data class Refuse(val code: CodeAccess) : SandboxPlan

    sealed interface Ready : SandboxPlan {
        val slot: SandboxSlot
        val filesFrom: SandboxSlot?
    }

    data class Reuse(override val slot: SandboxSlot, override val filesFrom: SandboxSlot?) : Ready

    companion object {
        fun decide(target: CodeAccess, installed: Set<SandboxSlot>, taken: Set<SandboxSlot>, own: SandboxSlot?): SandboxPlan {
            if (!target.runsCode) return NotNeeded
            if (own != null && SandboxAssignment.fits(own, target)) return if (own in installed) Reuse(own, null) else Refuse(target)
            val free = SandboxSlot.entries.filter { SandboxAssignment.fits(it, target) && it !in taken && it != own }
            val slot = free.firstOrNull { it in installed } ?: return Refuse(target)
            return Reuse(slot, filesFrom = own?.takeIf { it in installed })
        }
    }
}
