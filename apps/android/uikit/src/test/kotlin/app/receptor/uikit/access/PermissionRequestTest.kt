package app.receptor.uikit.access

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PermissionRequestTest {
    @Test fun `a refusal Android will ask about again keeps the ordinary button`() {
        assertEquals(emptySet(), listRefusedForGood(mapOf("sms" to false)) { true })
    }

    @Test fun `only what Android won't ask about again is refused for good`() {
        assertEquals(setOf("sms"), listRefusedForGood(mapOf("sms" to false, "phone" to true, "camera" to false)) { it == "camera" })
    }

    @Test fun `an allowed or interrupted request is not a refusal`() {
        assertEquals(emptySet(), listRefusedForGood(mapOf("sms" to true)) { false })
        assertEquals(emptySet(), listRefusedForGood(emptyMap()) { false })
    }

    @Test fun `a refusal counts only for the permissions it was about`() {
        val request = PermissionRequest(listOf("precise")) {}
        assertTrue(request.isRefused(listOf("approximate", "precise")))
        assertFalse(request.isRefused(listOf("always")))
    }
}
