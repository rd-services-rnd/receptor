package app.receptor.module.sms.access

import kotlin.test.Test
import kotlin.test.assertEquals

class TextsPermissionsTest {
    private val all = TextsPermissions(canRead = true, canReceive = true, canSend = true, hasDefaultSim = true)

    @Test fun `any missing permission is asked for before the SIM`() {
        listOf(all.copy(canRead = false), all.copy(canReceive = false), all.copy(canSend = false, hasDefaultSim = false)).forEach {
            assertEquals(TextsNeed.PERMISSION, it.toNeed(isRefused = false))
            assertEquals(TextsNeed.WAY_PAST_REFUSAL, it.toNeed(isRefused = true))
        }
    }

    @Test fun `an earlier refusal is forgotten once Android allows texts`() {
        assertEquals(TextsNeed.NOTHING, all.toNeed(isRefused = true))
        assertEquals(TextsNeed.DEFAULT_SIM, all.copy(hasDefaultSim = false).toNeed(isRefused = true))
    }
}
