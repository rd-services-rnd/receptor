package receptor.core.sandbox

import receptor.core.policy.CodeAccess
import receptor.core.sandbox.SandboxSlot.OFFLINE1
import receptor.core.sandbox.SandboxSlot.OFFLINE2
import receptor.core.sandbox.SandboxSlot.OFFLINE3
import receptor.core.sandbox.SandboxSlot.OFFLINE4
import receptor.core.sandbox.SandboxSlot.ONLINE1
import receptor.core.sandbox.SandboxSlot.ONLINE2
import receptor.core.sandbox.SandboxSlot.ONLINE4
import kotlin.test.Test
import kotlin.test.assertEquals

class SandboxPlanTest {
    private val offline = setOf(OFFLINE1, OFFLINE2, OFFLINE3, OFFLINE4)

    @Test fun aModeWithoutCodeNeedsNoSandbox() {
        assertEquals(SandboxPlan.NotNeeded, SandboxPlan.decide(CodeAccess.NONE, emptySet(), emptySet(), own = null))
        assertEquals(SandboxPlan.NotNeeded, SandboxPlan.decide(CodeAccess.NONE, offline, emptySet(), own = OFFLINE1))
    }

    @Test fun aFreeInstalledSlotIsReused() {
        assertEquals(SandboxPlan.Reuse(OFFLINE3, filesFrom = null), SandboxPlan.decide(CodeAccess.OFFLINE, setOf(OFFLINE3), emptySet(), own = null))
        assertEquals(SandboxPlan.Reuse(ONLINE4, filesFrom = null), SandboxPlan.decide(CodeAccess.ONLINE, setOf(OFFLINE1, ONLINE4), emptySet(), own = null))
    }

    @Test fun theFirstFreeInstalledSlotOfTheKindIsReused() {
        val everySlot = SandboxSlot.entries.toSet()
        assertEquals(SandboxPlan.Reuse(OFFLINE1, filesFrom = null), SandboxPlan.decide(CodeAccess.OFFLINE, everySlot, emptySet(), own = null))
        assertEquals(SandboxPlan.Reuse(ONLINE1, filesFrom = null), SandboxPlan.decide(CodeAccess.ONLINE, everySlot, emptySet(), own = null))
        assertEquals(SandboxPlan.Reuse(OFFLINE3, filesFrom = null), SandboxPlan.decide(CodeAccess.OFFLINE, everySlot, setOf(OFFLINE1, OFFLINE2), own = null))
    }

    @Test fun missingOrOccupiedPackagesCannotBeAssigned() {
        assertEquals(SandboxPlan.Refuse(CodeAccess.OFFLINE), SandboxPlan.decide(CodeAccess.OFFLINE, emptySet(), emptySet(), own = null))
        assertEquals(SandboxPlan.Refuse(CodeAccess.ONLINE), SandboxPlan.decide(CodeAccess.ONLINE, offline, emptySet(), own = null))
        assertEquals(SandboxPlan.Refuse(CodeAccess.OFFLINE), SandboxPlan.decide(CodeAccess.OFFLINE, setOf(OFFLINE1), setOf(OFFLINE1), own = null))
    }

    @Test fun aMoveIsRefusedWhenEverySlotOfTheKindIsTaken() {
        assertEquals(SandboxPlan.Refuse(CodeAccess.OFFLINE), SandboxPlan.decide(CodeAccess.OFFLINE, offline, offline, own = null))
        assertEquals(SandboxPlan.Refuse(CodeAccess.OFFLINE), SandboxPlan.decide(CodeAccess.OFFLINE, emptySet(), offline, own = null))
    }

    @Test fun theAgentsOwnKeptSlotIsUsedAgainWithItsFiles() {
        assertEquals(SandboxPlan.Reuse(OFFLINE2, filesFrom = null), SandboxPlan.decide(CodeAccess.OFFLINE, offline, offline - OFFLINE2, own = OFFLINE2))
        assertEquals(SandboxPlan.Refuse(CodeAccess.OFFLINE), SandboxPlan.decide(CodeAccess.OFFLINE, emptySet(), offline - OFFLINE2, own = OFFLINE2))
    }

    @Test fun aSlotOfTheOtherKindMovesItsFilesToTheNewSlot() {
        assertEquals(SandboxPlan.Refuse(CodeAccess.ONLINE), SandboxPlan.decide(CodeAccess.ONLINE, offline, setOf(OFFLINE1), own = OFFLINE1))
        assertEquals(SandboxPlan.Reuse(OFFLINE1, filesFrom = ONLINE2), SandboxPlan.decide(CodeAccess.OFFLINE, setOf(OFFLINE1, ONLINE2), setOf(ONLINE2), own = ONLINE2))
    }

    @Test fun aMoveToTheOtherKindIsRefusedWhenThatKindIsFull() {
        val online = SandboxSlot.entries.filter { it.hasInternet }.toSet()
        assertEquals(SandboxPlan.Refuse(CodeAccess.ONLINE), SandboxPlan.decide(CodeAccess.ONLINE, offline + online, online + OFFLINE1, own = OFFLINE1))
    }

    @Test fun anUninstalledOldSlotIsNotAFileSource() {
        assertEquals(SandboxPlan.Reuse(ONLINE1, filesFrom = null),
            SandboxPlan.decide(CodeAccess.ONLINE, setOf(ONLINE1), emptySet(), own = OFFLINE1))
    }
}
