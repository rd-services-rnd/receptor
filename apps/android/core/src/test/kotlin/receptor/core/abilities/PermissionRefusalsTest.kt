package receptor.core.abilities

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PermissionRefusalsTest {
    private val contacts = "READ_CONTACTS"
    private val calendar = "READ_CALENDAR"

    @Test
    fun `a first denial leaves the permission askable and is not silent`() {
        val refusal = PermissionRefusals.build(refused = setOf(contacts), rationaleBefore = emptySet(), rationaleAfter = setOf(contacts))
        assertEquals(emptySet(), refusal.blocked)
        assertFalse(refusal.isSilent)
    }

    @Test
    fun `a second denial blocks the permission but the owner saw the prompt`() {
        val refusal = PermissionRefusals.build(refused = setOf(contacts), rationaleBefore = setOf(contacts), rationaleAfter = emptySet())
        assertEquals(setOf(contacts), refusal.blocked)
        assertFalse(refusal.isSilent)
    }

    @Test
    fun `a refusal that came back with no prompt is silent and blocked`() {
        val refusal = PermissionRefusals.build(refused = setOf(contacts), rationaleBefore = emptySet(), rationaleAfter = emptySet())
        assertEquals(setOf(contacts), refusal.blocked)
        assertTrue(refusal.isSilent)
    }

    @Test
    fun `a request the owner answered shows the prompt so only the blocked permission is silent`() {
        val refusal = PermissionRefusals.build(
            refused = setOf(contacts, calendar), rationaleBefore = emptySet(), rationaleAfter = setOf(calendar),
        )
        assertEquals(setOf(contacts), refusal.blocked)
        assertFalse(refusal.isSilent)
    }

    @Test
    fun `nothing refused is neither blocked nor silent`() {
        val refusal = PermissionRefusals.build(refused = emptySet(), rationaleBefore = emptySet(), rationaleAfter = emptySet())
        assertEquals(emptySet(), refusal.blocked)
        assertFalse(refusal.isSilent)
    }

    @Test
    fun `background location is blocked after a refusal but never silent because Android shows its own page`() {
        val background = AskablePermissions.ACCESS_BACKGROUND_LOCATION
        val refusal = PermissionRefusals.build(refused = setOf(background), rationaleBefore = emptySet(), rationaleAfter = emptySet())
        assertEquals(setOf(background), refusal.blocked)
        assertFalse(refusal.isSilent)
    }

    @Test
    fun `a granted permission leaves the blocked set and a refused one joins it`() {
        val blocked = PermissionRefusals.toBlocked(before = setOf(contacts, calendar), refusal = PermissionRefusal(setOf("READ_SMS"), false), granted = setOf(contacts))
        assertEquals(setOf(calendar, "READ_SMS"), blocked)
    }
}
