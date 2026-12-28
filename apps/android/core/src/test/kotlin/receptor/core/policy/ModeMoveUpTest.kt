package receptor.core.policy

import receptor.core.cli.Outbound
import receptor.core.net.StarterSite
import receptor.core.sandbox.SandboxPlan
import receptor.core.sandbox.SandboxSlot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class ModeMoveUpTest {
    private val reuse = SandboxPlan.Reuse(SandboxSlot.entries.first(), filesFrom = null)

    private fun plan(from: AgentMode, to: AgentMode) = AgentChange.UseMode(to).plan(AgentRecord.build(from))

    private fun build(from: AgentMode, to: AgentMode, sandbox: SandboxPlan = reuse, riskAfter: RiskLevel = RiskLevel.STANDARD, runningJobs: Int? = null) =
        ModeMoveUp.build(ModeMoveUp.Target.Mode(to), plan(from, to), sandbox, RiskLevel.STANDARD, riskAfter, runningJobs)

    @Test fun onlyAWideningMoveToACodeModeIsAMoveUp() {
        val movesUp = AgentMode.entries.flatMap { from -> AgentMode.entries.map { from to it } }
            .filter { (from, to) -> ModeMoveUp.findTarget(AgentChange.UseMode(to), plan(from, to)) != null }
        assertEquals(
            setOf(AgentMode.TRUSTED, AgentMode.AUTOPILOT, AgentMode.FULL_ACCESS),
            movesUp.map { it.second }.toSet(),
        )
        assertNull(ModeMoveUp.findTarget(AgentChange.UseMode(AgentMode.TRUSTED), plan(AgentMode.AUTOPILOT, AgentMode.TRUSTED)))
        assertNull(ModeMoveUp.findTarget(AgentChange.SetInternet(InternetAccess.ANY_SITE), plan(AgentMode.CAREFUL, AgentMode.TRUSTED)))
        assertNull(ModeMoveUp.findTarget(AgentChange.SetAsking(Outbound.TEXTS, false), plan(AgentMode.CAREFUL, AgentMode.TRUSTED)))
    }

    @Test fun turningCodeOnIsAMoveUpAndTurningItOffIsNot() {
        val turnOn = AgentChange.SetCode(true)
        assertEquals(ModeMoveUp.Target.RunCode, ModeMoveUp.findTarget(turnOn, turnOn.plan(AgentRecord.build(AgentMode.CAREFUL))))
        val turnOff = AgentChange.SetCode(false)
        assertNull(ModeMoveUp.findTarget(turnOff, turnOff.plan(AgentRecord.build(AgentMode.TRUSTED))))
    }

    @Test fun turningCodeOnLeadsWithRunningItOffline() {
        val plan = AgentChange.SetCode(true).plan(AgentRecord.build(AgentMode.CAREFUL))
        assertEquals(
            ModeMoveUp(ModeMoveUp.Target.RunCode, ModeMoveUp.Lead.CODE_OFFLINE, InternetAccess.OFF, stoppedJobs = null, ModeMoveUp.Notice.RiskRises(RiskLevel.RAISED)),
            ModeMoveUp.build(ModeMoveUp.Target.RunCode, plan, reuse, RiskLevel.STANDARD, RiskLevel.RAISED, runningJobs = null),
        )
        assertEquals(
            ModeMoveUp.Notice.NoSlot(CodeAccess.OFFLINE),
            ModeMoveUp.build(ModeMoveUp.Target.RunCode, plan, SandboxPlan.Refuse(CodeAccess.OFFLINE), RiskLevel.STANDARD, RiskLevel.RAISED, runningJobs = null).notice,
        )
    }

    @Test fun eachCodeModeHasItsOwnLeadAndInternetLine() {
        assertEquals(ModeMoveUp.Lead.ANY_APP_OFFLINE to InternetAccess.OFF, build(AgentMode.CAREFUL, AgentMode.TRUSTED).let { it.lead to it.internet })
        assertEquals(ModeMoveUp.Lead.WITHOUT_ASKING_ALLOWED_SITES to InternetAccess.ALLOWED_SITES, build(AgentMode.CAREFUL, AgentMode.AUTOPILOT).let { it.lead to it.internet })
        assertEquals(ModeMoveUp.Lead.EVERYTHING_ONLINE to InternetAccess.ANY_SITE, build(AgentMode.CAREFUL, AgentMode.FULL_ACCESS).let { it.lead to it.internet })
    }

    @Test fun onlyAMoveUpToAutopilotOffersSuggestedSitesWhileNoSiteIsAllowed() {
        val offering = listOf(AgentMode.TRUSTED, AgentMode.AUTOPILOT, AgentMode.FULL_ACCESS)
            .filter { StarterSite.shouldOffer(build(AgentMode.CAREFUL, it).internet, allowed = emptyList(), blocked = emptyList()) }
        assertEquals(listOf(AgentMode.AUTOPILOT), offering)
        val autopilot = build(AgentMode.TRUSTED, AgentMode.AUTOPILOT)
        assertFalse(StarterSite.shouldOffer(autopilot.internet, allowed = StarterSite.WIKIPEDIA.patterns, blocked = emptyList()))
    }

    @Test fun aRisingRiskLevelIsNamed() {
        assertEquals(ModeMoveUp.Notice.RiskRises(RiskLevel.RAISED), build(AgentMode.CAREFUL, AgentMode.TRUSTED, reuse, RiskLevel.RAISED).notice)
    }

    @Test fun anUnchangedRiskLevelNeedsNoWarning() {
        assertEquals(ModeMoveUp.Notice.None, build(AgentMode.CAREFUL, AgentMode.TRUSTED, reuse).notice)
    }

    @Test fun noFreeSlotReplacesEveryOtherNotice() {
        val refused = build(AgentMode.CAREFUL, AgentMode.AUTOPILOT, SandboxPlan.Refuse(CodeAccess.OFFLINE), RiskLevel.HIGH)
        assertEquals(ModeMoveUp.Notice.NoSlot(CodeAccess.OFFLINE), refused.notice)
    }

    @Test fun runningJobsAreCountedOnlyWhenTheSandboxChanges() {
        assertNull(build(AgentMode.TRUSTED, AgentMode.AUTOPILOT, runningJobs = 2).stoppedJobs)
        assertEquals(2, build(AgentMode.AUTOPILOT, AgentMode.FULL_ACCESS, runningJobs = 2).stoppedJobs)
        assertEquals(2, build(AgentMode.TRUSTED, AgentMode.FULL_ACCESS, runningJobs = 2).stoppedJobs)
        assertNull(build(AgentMode.AUTOPILOT, AgentMode.FULL_ACCESS, runningJobs = 0).stoppedJobs)
        assertNull(build(AgentMode.AUTOPILOT, AgentMode.FULL_ACCESS, runningJobs = null).stoppedJobs)
        assertNull(build(AgentMode.CAREFUL, AgentMode.TRUSTED, runningJobs = 2).stoppedJobs)
    }
}
