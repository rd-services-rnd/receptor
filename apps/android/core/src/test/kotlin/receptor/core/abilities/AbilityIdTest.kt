package receptor.core.abilities

import receptor.core.constantNamesFollowingKeys
import kotlin.test.Test
import kotlin.test.assertEquals

class AbilityIdTest {
    @Test fun existingAgentsNeedExplicitCameraAndMessageGrants() {
        assertEquals(listOf(AbilityId.AGENT_NOTIFICATIONS, AbilityId.CAMERA), AbilityId.entries.filter { it.needsAgentOptIn })
    }

    @Test
    fun `ability ids keep their stored names`() {
        assertEquals(
            listOf("notifications", "screen", "health", "location", "messages", "contacts", "files", "usage", "sensors", "agent_notifications", "camera", "playback"),
            AbilityId.entries.map { it.key },
        )
    }

    @Test
    fun `stored names are found again and unknown ones are not`() {
        assertEquals(AbilityId.MESSAGES, AbilityId.find("messages"))
        assertEquals(null, AbilityId.find("boundary"))
        assertEquals(null, AbilityId.find(null))
    }

    @Test
    fun `each constant is named after its stored name, so a branch reads as the name it matches`() {
        assertEquals(constantNamesFollowingKeys(AbilityId.entries) { it.key }, AbilityId.entries.map { it.name })
    }
}
