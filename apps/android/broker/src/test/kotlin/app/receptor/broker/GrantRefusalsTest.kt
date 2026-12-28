package app.receptor.broker

import app.receptor.broker.abilities.GrantRefusals
import kotlin.test.Test
import kotlin.test.assertEquals
import receptor.core.abilities.PermissionRefusal

class GrantRefusalsTest {
    @Test
    fun `a refusal one screen records is blocked for every screen`() {
        val refusals = GrantRefusals()
        refusals.record(PermissionRefusal(setOf("READ_CONTACTS"), isSilent = false), granted = emptySet())
        assertEquals(setOf("READ_CONTACTS"), refusals.blocked)
    }

    @Test
    fun `a permission the owner grants later stops being blocked`() {
        val refusals = GrantRefusals()
        refusals.record(PermissionRefusal(setOf("READ_CONTACTS", "READ_CALENDAR"), isSilent = false), granted = emptySet())
        refusals.record(PermissionRefusal(emptySet(), isSilent = false), granted = setOf("READ_CONTACTS"))
        assertEquals(setOf("READ_CALENDAR"), refusals.blocked)
    }

    @Test
    fun `nothing is blocked before any refusal`() {
        assertEquals(emptySet(), GrantRefusals().blocked)
    }
}
