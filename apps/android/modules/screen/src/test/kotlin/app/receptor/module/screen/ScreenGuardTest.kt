package app.receptor.module.screen

import receptor.core.modules.screen.ScreenCall
import receptor.core.modules.screen.ScreenRefusal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ScreenGuardTest {
    private var avoided: Set<String>? = null
    private var notices = 0
    private val guard = ScreenGuard({ avoided }, { notices++ })

    @Test fun aWindowGapDuringLaunchCanBePolledWithoutAllowingAnAct() {
        assertEquals(null, frontForCall(ScreenCall.FRONT_APP) { null })
        assertEquals("example.app", frontForCall(ScreenCall.FRONT_APP) { "example.app" })
        assertFailsWith<ModuleCallFailure> { frontForCall(ScreenCall.OPEN_ACTIVITY) { null } }
        assertFailsWith<ModuleCallFailure> { frontForCall(ScreenCall.FRONT_APP) { guard.refuse() } }
    }

    @Test fun onlyTheVerifiedCallerCanConsumeTheCapabilityOnceBeforeExpiry() {
        val use = PinUse(10)
        assertFalse(use.claim(false, 1))
        assertTrue(use.claim(true, 2))
        assertFalse(use.claim(true, 3))
        assertFalse(PinUse(10).claim(true, 10))
    }

    @Test fun anEmptyOwnerSelectionDiffersFromMissingSetup() {
        assertFalse(guard.isAllowed("example.app", 1, false))
        avoided = emptySet()
        assertTrue(guard.isAllowed("example.app", 1, false))
        assertFalse(guard.isAllowed(null, null, false))
    }

    @Test fun aChangeOfAppOrOwnerSelectionTakesEffectOnTheNextCheck() {
        avoided = setOf("example.other")
        guard.requireAllowed("example.app", 1, false)
        assertFalse(guard.isAllowed("example.other", 2, false))
        avoided = setOf("example.app")
        repeat(3) {
            val refusal = assertFailsWith<ModuleCallFailure> { guard.requireAllowed("example.app", 1, false) }
            assertEquals(ScreenRefusal.UNAVAILABLE, refusal.reason)
        }
        assertEquals(1, notices)
        guard.onAllowedRequest()
        assertFailsWith<ModuleCallFailure> { guard.requireAllowed("example.app", 1, false) }
        assertEquals(2, notices)
    }

    @Test fun sensitiveFieldsAndKnownSecureWindowsStayBlocked() {
        avoided = emptySet()
        assertFalse(guard.isAllowed("example.app", 1, true))
        guard.markSecure(1)
        assertFalse(guard.isAllowed("example.app", 1, false))
        assertTrue(guard.isAllowed("example.app", 2, false))
    }
}
