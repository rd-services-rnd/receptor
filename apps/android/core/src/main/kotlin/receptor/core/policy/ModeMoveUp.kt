package receptor.core.policy

import receptor.core.sandbox.SandboxPlan

data class ModeMoveUp(val target: Target, val lead: Lead, val internet: InternetAccess, val stoppedJobs: Int?, val notice: Notice) {
    sealed interface Target {
        data class Mode(val mode: AgentMode) : Target

        data object RunCode : Target
    }

    enum class Lead { ANY_APP_OFFLINE, WITHOUT_ASKING_ALLOWED_SITES, EVERYTHING_ONLINE, CODE_OFFLINE }

    sealed interface Notice {
        data class NoSlot(val code: CodeAccess) : Notice

        data class RiskRises(val level: RiskLevel) : Notice

        data object None : Notice
    }

    companion object {
        fun findTarget(change: AgentChange, plan: AgentPlan): Target? {
            if (!plan.needsFingerprint || !plan.after.settings.code.runsCode) return null
            return when (change) {
                is AgentChange.UseMode -> Target.Mode(change.mode)
                is AgentChange.SetCode -> Target.RunCode
                else -> null
            }
        }

        fun build(target: Target, plan: AgentPlan, sandbox: SandboxPlan, riskNow: RiskLevel, riskAfter: RiskLevel, runningJobs: Int?): ModeMoveUp {
            val before = plan.before.settings.code
            val movesSandbox = before.runsCode && before != plan.after.settings.code
            return ModeMoveUp(
                target,
                toLead(target),
                internet = plan.after.settings.internet,
                stoppedJobs = runningJobs?.takeIf { movesSandbox && it > 0 },
                notice = buildNotice(sandbox, riskNow, riskAfter),
            )
        }

        private fun toLead(target: Target): Lead = when (target) {
            is Target.Mode -> toLead(target.mode.settings)
            Target.RunCode -> Lead.CODE_OFFLINE
        }

        private fun toLead(settings: AgentSettings): Lead = when {
            settings.riskyAbilities.isNotEmpty() -> Lead.EVERYTHING_ONLINE
            settings.internet == InternetAccess.ALLOWED_SITES -> Lead.WITHOUT_ASKING_ALLOWED_SITES
            else -> Lead.ANY_APP_OFFLINE
        }

        private fun buildNotice(sandbox: SandboxPlan, riskNow: RiskLevel, riskAfter: RiskLevel): Notice {
            if (sandbox is SandboxPlan.Refuse) return Notice.NoSlot(sandbox.code)
            return if (riskAfter > riskNow) Notice.RiskRises(riskAfter) else Notice.None
        }
    }
}
