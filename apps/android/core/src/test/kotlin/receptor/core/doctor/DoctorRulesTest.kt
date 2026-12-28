package receptor.core.doctor

import receptor.core.features.Features
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DoctorRulesTest {
    private fun find(facts: DoctorFacts, check: Check) = DoctorRules.listFindings(facts).single { it.check == check }

    @Test fun aHealthyPixelHasOnlyOkFindings() {
        val findings = DoctorRules.listFindings(DoctorFixtures.healthy())
        assertEquals(setOf(FindingStatus.OK), findings.map { it.status }.toSet())
        assertEquals(
            listOf(Check.ANDROID, Check.RECEPTOR_BATTERY, Check.RECEPTOR_BACKGROUND, Check.RECEPTOR_STANDBY_BUCKET, Check.SHELL_RUNNING,
                Check.ACCESSIBILITY, Check.NOTIFICATION_LISTENER, Check.AUTOSTART, Check.CHILD_PROCESSES),
            findings.map { it.check },
        )
    }

    @Test fun theBaseAppLeavesOutTheAccessibilityCheck() {
        val findings = DoctorRules.listFindings(DoctorFixtures.healthy().copy(features = Features.BASE))
        assertEquals(DoctorRules.listFindings(DoctorFixtures.healthy()).map { it.check } - Check.ACCESSIBILITY, findings.map { it.check })
    }

    @Test fun batteryOptimisationGivesTheVendorsOwnPath() {
        val samsung = DoctorFixtures.healthy(DeviceFacts("samsung", "samsung", "SM-S921B", "14", 34, "2026-09-01"))
        val facts = samsung.copy(receptor = AppFacts(isBatteryUnrestricted = false, StandbyBucket.UNKNOWN, BackgroundRestriction.UNKNOWN))
        val battery = find(facts, Check.RECEPTOR_BATTERY)
        assertEquals(FindingStatus.PROBLEM, battery.status)
        assertTrue(battery.advice!!.startsWith("Settings > Battery > Background usage limits"))
        assertEquals(SettingsScreen.BATTERY_OPTIMISATION, battery.settings)
        assertEquals(FindingStatus.UNKNOWN, find(facts, Check.RECEPTOR_BACKGROUND).status)
    }

    @Test fun autostartIsCheckedByHandWhereItCantBeRead() {
        val xiaomi = find(DoctorFixtures.healthy(DeviceFacts("Xiaomi", "Redmi", "23090RA98G", "14", 34, "2026-08-01")), Check.AUTOSTART)
        assertEquals(FindingStatus.UNKNOWN, xiaomi.status)
        assertEquals(SettingsScreen.XIAOMI_AUTOSTART, xiaomi.settings)
        assertEquals(FindingStatus.OK, find(DoctorFixtures.healthy(), Check.AUTOSTART).status)
    }

    @Test fun aStandbyBucketItCantReadIsLeftOut() {
        val facts = DoctorFixtures.healthy().copy(receptor = DoctorFixtures.unrestricted.copy(standbyBucket = StandbyBucket.UNKNOWN))
        assertTrue(DoctorRules.listFindings(facts).none { it.check == Check.RECEPTOR_STANDBY_BUCKET })
    }

    @Test fun rareAndRestrictedBucketsNeedAction() {
        fun bucket(b: StandbyBucket) = find(DoctorFixtures.healthy().copy(receptor = DoctorFixtures.unrestricted.copy(standbyBucket = b)), Check.RECEPTOR_STANDBY_BUCKET).status
        assertEquals(FindingStatus.ATTENTION, bucket(StandbyBucket.RARE))
        assertEquals(FindingStatus.PROBLEM, bucket(StandbyBucket.RESTRICTED))
        assertEquals(FindingStatus.OK, bucket(StandbyBucket.EXEMPT))
    }

    @Test fun aRestrictedAppIsAProblem() {
        val facts = DoctorFixtures.healthy().copy(receptor = AppFacts(isBatteryUnrestricted = false, StandbyBucket.ACTIVE, BackgroundRestriction.RESTRICTED))
        assertEquals(FindingStatus.PROBLEM, find(facts, Check.RECEPTOR_BACKGROUND).status)
    }

    @Test fun aServiceThatIsOnButUnboundIsAProblem() {
        val facts = DoctorFixtures.healthy().copy(accessibility = ServiceFacts(isEnabled = true, isBound = false), notificationListener = ServiceFacts(isEnabled = false, isBound = false))
        assertEquals(FindingStatus.PROBLEM, find(facts, Check.ACCESSIBILITY).status)
        assertEquals(FindingStatus.ATTENTION, find(facts, Check.NOTIFICATION_LISTENER).status)
    }

    @Test fun theChildProcessLimitNeedsAttentionWhenOn() {
        assertEquals(FindingStatus.ATTENTION, find(DoctorFixtures.healthy().copy(childProcesses = ChildProcessLimit.LIMITED), Check.CHILD_PROCESSES).status)
        assertEquals(FindingStatus.UNKNOWN, find(DoctorFixtures.healthy().copy(childProcesses = ChildProcessLimit.UNKNOWN), Check.CHILD_PROCESSES).status)
    }

    @Test fun theShellIsJudgedByItsCondition() {
        fun shell(c: ShellCondition) = find(DoctorFixtures.healthy().copy(shell = c), Check.SHELL_RUNNING).status
        assertEquals(FindingStatus.OK, shell(ShellCondition.Reporting(30_000)))
        assertEquals(FindingStatus.OK, shell(ShellCondition.Paused))
        assertEquals(FindingStatus.ATTENTION, shell(ShellCondition.Silent(ShellReport.STALE_AFTER_MS)))
        assertEquals(FindingStatus.ATTENTION, shell(ShellCondition.Silent(null)))
        assertEquals(FindingStatus.ATTENTION, shell(ShellCondition.Starting))
        assertEquals(FindingStatus.PROBLEM, shell(ShellCondition.NotRunning(1_000)))
        assertEquals(FindingStatus.PROBLEM, shell(ShellCondition.StartFailed("port in use")))
    }
}
