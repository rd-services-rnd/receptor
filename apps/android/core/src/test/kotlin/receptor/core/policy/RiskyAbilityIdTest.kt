package receptor.core.policy

import kotlin.test.Test
import kotlin.test.assertEquals

class RiskyAbilityIdTest {
    @Test fun thereAreTenRiskyAbilitiesAndRunningCodeIsNotOne() {
        assertEquals(10, RiskyAbilityId.entries.size)
        assertEquals(null, RiskyAbilityId.entries.firstOrNull { it.key == "shell" })
    }

    @Test fun theTenIdsAndLevelsKeepEveryStoredByte() {
        assertEquals(listOf(
            "read_codes" to RiskLevel.HIGH,
            "pass_codes" to RiskLevel.HIGH,
            "passwords" to RiskLevel.HIGH,
            "settings" to RiskLevel.SEVERE,
            "permissions" to RiskLevel.SEVERE,
            "full_access" to RiskLevel.HIGHEST,
            "unlock_pin" to RiskLevel.HIGHEST,
            "self_screens" to RiskLevel.HIGHEST,
            "self_approve" to RiskLevel.HIGHEST,
            "camera" to RiskLevel.HIGHEST,
        ), RiskyAbilityId.entries.map { it.key to it.level })
    }

    @Test fun onlyUnlockWithYourPinDeletesTheSavedPinWhenSwitchedOff() {
        assertEquals(listOf(RiskyAbilityId.UNLOCK_PIN), RiskyAbilityId.entries.filter { it.deletesSavedPinWhenOff })
    }
}
