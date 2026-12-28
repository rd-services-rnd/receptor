package receptor.core.policy

import receptor.core.abilities.AbilityId
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AgentAbilityChangeTest {
    @Test fun turningAnAgentsAbilityOnNeedsTheFingerprintAndTurningItOffDoesNot() {
        AbilityId.entries.forEach { ability ->
            assertTrue(AgentAbilityChange(ability, isOn = true).needsFingerprint, ability.key)
            assertFalse(AgentAbilityChange(ability, isOn = false).needsFingerprint, ability.key)
        }
    }
}
